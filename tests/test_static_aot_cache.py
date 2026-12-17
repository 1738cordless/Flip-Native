#!/usr/bin/env python3
"""Host tests for StaticAotCache (Phase 8 block cache bookkeeping).

Compiles the pure C++ cache module (android/app/src/main/cpp/StaticAot/
StaticAotCache.cpp) through tests/static_aot_cache_bridge.cpp and verifies:

  - cache key identity (CPU, ARM/Thumb mode, region, physical offset, guest PC)
  - page-generation invalidation on code writes / JIT invalidations
  - spanning-page entries and per-page pin transitions
  - negative (miss) entries bounded and expired by writes
  - LRU eviction under block-count and byte budgets
  - deferred payload release while a caller still holds an entry (the
    reentrancy guarantee: invalidating/evicting an executing block must not
    unmap it until the runner drops its reference)
  - region/global flush semantics

The cache module itself has no core dependencies; the melonDS hook wiring is
compiled for Android only and is not exercised by these host tests.
"""
import ctypes
import os
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
CPP = ROOT / "android/app/src/main/cpp"
DLL = Path(os.environ.get("TMPDIR", "E:/Hermes/profiles/coder/cache/scratch")) / "flip_static_aot_cache_test.dll"

subprocess.run([
    "g++", "-std=c++17", "-shared", "-static", "-O2", "-I", str(CPP),
    str(ROOT / "tests/static_aot_cache_bridge.cpp"),
    str(CPP / "StaticAot/StaticAotCache.cpp"),
    "-o", str(DLL),
], check=True)

lib = ctypes.CDLL(str(DLL))

U32 = ctypes.c_uint32
U64 = ctypes.c_uint64

lib.aot_cache_reset.restype = None
lib.aot_cache_reset.argtypes = [U32, U32, U32]

lib.aot_cache_insert.restype = U32
lib.aot_cache_insert.argtypes = [U32, U32, U32, U32, ctypes.c_int, U32, U32, U32, U32,
                                 ctypes.POINTER(U32), ctypes.POINTER(U32)]

lib.aot_cache_lookup_handle.restype = U64
lib.aot_cache_lookup_handle.argtypes = [U32, U32, U32, U32, ctypes.c_int]

lib.aot_cache_handle_payload.restype = U32
lib.aot_cache_handle_payload.argtypes = [U64]
lib.aot_cache_handle_release.restype = None
lib.aot_cache_handle_release.argtypes = [U64]

lib.aot_cache_insert_miss.restype = None
lib.aot_cache_insert_miss.argtypes = [U32, U32, U32, U32, ctypes.c_int, U32,
                                      ctypes.POINTER(U32), ctypes.POINTER(U32)]

lib.aot_cache_is_miss.restype = ctypes.c_int
lib.aot_cache_is_miss.argtypes = [U32, U32, U32, U32, ctypes.c_int]

lib.aot_cache_invalidate_bytes.restype = ctypes.c_int
lib.aot_cache_invalidate_bytes.argtypes = [U32, U32, U32]
lib.aot_cache_invalidate_region.restype = ctypes.c_int
lib.aot_cache_invalidate_region.argtypes = [U32]
lib.aot_cache_set_limits.restype = None
lib.aot_cache_set_limits.argtypes = [U32, U32, U32]
lib.aot_cache_flush_all.restype = ctypes.c_int
lib.aot_cache_flush_all.argtypes = []

lib.aot_cache_page_pinned.restype = ctypes.c_int
lib.aot_cache_page_pinned.argtypes = [U32, U32, U32]

lib.aot_cache_page_changes.restype = U32
lib.aot_cache_page_changes.argtypes = [ctypes.POINTER(U32), ctypes.POINTER(U32),
                                       ctypes.POINTER(U32), U32]

for name in ("aot_cache_block_count", "aot_cache_byte_count", "aot_cache_miss_count",
             "aot_cache_released_count"):
    fn = getattr(lib, name)
    fn.restype = U32
    fn.argtypes = []

lib.aot_cache_page_generation.restype = U32
lib.aot_cache_page_generation.argtypes = [U32, U32]
lib.aot_cache_released_id.restype = U32
lib.aot_cache_released_id.argtypes = [U32]
for name in ("aot_cache_stat_lookups", "aot_cache_stat_hits", "aot_cache_stat_stale",
             "aot_cache_stat_evictions", "aot_cache_stat_miss_evictions",
             "aot_cache_stat_invalidations"):
    fn = getattr(lib, name)
    fn.restype = U64
    fn.argtypes = []

PAGE = 0x1000
REGION_MAINRAM = 4
REGION_SHARED = 5
REGION_ITCM = 1
DEFAULT_LIMITS = (64, 1 << 20, 16)


def reset(limits=DEFAULT_LIMITS):
    lib.aot_cache_reset(*limits)


def make_arrays(pages):
    n = len(pages)
    r = (U32 * n)(*[p[0] for p in pages])
    p = (U32 * n)(*[p[1] for p in pages])
    return n, r, p


def insert(cpu=0, region=REGION_MAINRAM, offset=0x2000, addr=0x02002000, thumb=0,
           pages=None, cost=0x1000, bytes_consumed=16, instr_count=4):
    if pages is None:
        pages = [(region, offset >> 12)]
    n, r, p = make_arrays(pages)
    return lib.aot_cache_insert(cpu, region, offset, addr, thumb, bytes_consumed, instr_count,
                                cost, n, r, p)


def lookup_handle(cpu=0, region=REGION_MAINRAM, offset=0x2000, addr=0x02002000, thumb=0):
    return lib.aot_cache_lookup_handle(cpu, region, offset, addr, thumb)


def lookup(cpu=0, region=REGION_MAINRAM, offset=0x2000, addr=0x02002000, thumb=0):
    h = lookup_handle(cpu, region, offset, addr, thumb)
    if not h:
        return 0
    payload = lib.aot_cache_handle_payload(h)
    lib.aot_cache_handle_release(h)
    return payload


def insert_miss(cpu=0, region=REGION_MAINRAM, offset=0x2000, addr=0x02002000, thumb=0,
                pages=None, size=16):
    if pages is None:
        pages = [(region, offset >> 12)]
    n, r, p = make_arrays(pages)
    lib.aot_cache_insert_miss(cpu, region, offset, addr, thumb, n, r, p)


def is_miss(cpu=0, region=REGION_MAINRAM, offset=0x2000, addr=0x02002000, thumb=0):
    return bool(lib.aot_cache_is_miss(cpu, region, offset, addr, thumb))


def take_changes(cap=128):
    R = (U32 * cap)()
    P = (U32 * cap)()
    F = (U32 * cap)()
    n = lib.aot_cache_page_changes(R, P, F, cap)
    return [(R[i], P[i], bool(F[i])) for i in range(n)]


def released_ids():
    return [lib.aot_cache_released_id(i) for i in range(lib.aot_cache_released_count())]


# ---------------------------------------------------------------------------
# Tests
# ---------------------------------------------------------------------------

def test_insert_lookup_hit():
    reset()
    pid = insert()
    assert pid == 1, pid
    assert lookup() == pid
    assert lookup() == pid
    assert lib.aot_cache_block_count() == 1
    assert lib.aot_cache_byte_count() == 0x1000
    assert lib.aot_cache_stat_lookups() == 2
    assert lib.aot_cache_stat_hits() == 2
    assert not is_miss()
    assert lib.aot_cache_released_count() == 0


def test_key_includes_cpu_thumb_addr_region_offset():
    reset()
    # Same physical page, different CPU / mode / guest PC / region / offset.
    ids = {
        "base": insert(cpu=0, thumb=0, addr=0x02002000, offset=0x2000, region=REGION_MAINRAM),
        "arm7": insert(cpu=1, thumb=0, addr=0x02002000, offset=0x2000, region=REGION_MAINRAM),
        "thumb": insert(cpu=0, thumb=1, addr=0x02002000, offset=0x2000, region=REGION_MAINRAM),
        "alias": insert(cpu=0, thumb=0, addr=0x02802000, offset=0x2000, region=REGION_MAINRAM),
        "region": insert(cpu=0, thumb=0, addr=0x03002000, offset=0x2000, region=REGION_SHARED),
        "offset": insert(cpu=0, thumb=0, addr=0x02003000, offset=0x3000, region=REGION_MAINRAM),
    }
    assert len(set(ids.values())) == len(ids), ids
    assert lib.aot_cache_block_count() == len(ids)
    assert lookup(cpu=0, thumb=0, addr=0x02002000, offset=0x2000) == ids["base"]
    assert lookup(cpu=1, thumb=0, addr=0x02002000, offset=0x2000) == ids["arm7"]
    assert lookup(cpu=0, thumb=1, addr=0x02002000, offset=0x2000) == ids["thumb"]
    assert lookup(cpu=0, thumb=0, addr=0x02802000, offset=0x2000) == ids["alias"]
    assert lookup(cpu=0, thumb=0, addr=0x03002000, offset=0x2000, region=REGION_SHARED) == ids["region"]
    assert lookup(cpu=0, thumb=0, addr=0x02003000, offset=0x3000) == ids["offset"]
    # A wrong key must miss.
    assert lookup(cpu=1, thumb=1, addr=0x02002000, offset=0x2000) == 0


def test_write_invalidates_only_touched_page_and_bumps_generation():
    reset()
    a = insert(offset=0x2000, addr=0x02002000, pages=[(REGION_MAINRAM, 5)])
    b = insert(offset=0x7000, addr=0x02007000, pages=[(REGION_MAINRAM, 7)])
    take_changes()  # drain pins
    gen5 = lib.aot_cache_page_generation(REGION_MAINRAM, 5)
    gen7 = lib.aot_cache_page_generation(REGION_MAINRAM, 7)

    changed = lib.aot_cache_invalidate_bytes(REGION_MAINRAM, 0x5000, 1)
    assert changed == 1
    assert lib.aot_cache_page_generation(REGION_MAINRAM, 5) == gen5 + 1
    assert lib.aot_cache_page_generation(REGION_MAINRAM, 7) == gen7
    assert lookup(offset=0x2000, addr=0x02002000) == 0
    assert lookup(offset=0x7000, addr=0x02007000) == b
    assert a != b
    # Dropped entry's payload is released once the cache dropped its reference.
    assert released_ids() == [a], released_ids()
    changes = take_changes()
    assert changes == [(REGION_MAINRAM, 5, False)], changes
    assert not lib.aot_cache_page_pinned(REGION_MAINRAM, 5 * PAGE, PAGE)
    assert lib.aot_cache_page_pinned(REGION_MAINRAM, 7 * PAGE, PAGE)
    assert lib.aot_cache_stat_invalidations() >= 1


def test_spanning_entry_invalidated_by_either_page():
    reset()
    a = insert(offset=0x5FF0, addr=0x02005FF0, bytes_consumed=32,
               pages=[(REGION_MAINRAM, 5), (REGION_MAINRAM, 6)])
    take_changes()
    assert lib.aot_cache_page_pinned(REGION_MAINRAM, 5 * PAGE, PAGE)
    assert lib.aot_cache_page_pinned(REGION_MAINRAM, 6 * PAGE, PAGE)

    # A write in the second page still invalidates the whole entry.
    assert lib.aot_cache_invalidate_bytes(REGION_MAINRAM, 0x6000, 1) == 1
    assert lookup(offset=0x5FF0, addr=0x02005FF0) == 0
    assert released_ids() == [a], released_ids()
    changes = take_changes()
    assert sorted(changes) == sorted([(REGION_MAINRAM, 5, False), (REGION_MAINRAM, 6, False)]), changes
    assert not lib.aot_cache_page_pinned(REGION_MAINRAM, 5 * PAGE, PAGE)
    assert not lib.aot_cache_page_pinned(REGION_MAINRAM, 6 * PAGE, PAGE)
    assert lib.aot_cache_block_count() == 0


def test_invalidate_bytes_page_span():
    reset()
    # Two adjacent pages 5 and 6; a write range ending in page 5 only touches 5.
    red = insert(offset=0x5000, addr=0x02005000, pages=[(REGION_MAINRAM, 5)])
    blue = insert(offset=0x6000, addr=0x02006000, pages=[(REGION_MAINRAM, 6)])
    take_changes()
    assert lib.aot_cache_invalidate_bytes(REGION_MAINRAM, 5 * PAGE + PAGE - 1, 1) == 1
    assert lookup(offset=0x5000, addr=0x02005000) == 0
    assert lookup(offset=0x6000, addr=0x02006000) == blue
    # Crossing the page boundary touches both.
    reset()
    red = insert(offset=0x5000, addr=0x02005000, pages=[(REGION_MAINRAM, 5)])
    blue = insert(offset=0x6000, addr=0x02006000, pages=[(REGION_MAINRAM, 6)])
    lib.aot_cache_invalidate_bytes(REGION_MAINRAM, 5 * PAGE + PAGE - 1, 2)
    assert lookup(offset=0x5000, addr=0x02005000) == 0
    assert lookup(offset=0x6000, addr=0x02006000) == 0
    assert red != blue and red and blue


def test_unregistered_page_write_is_noop():
    reset()
    insert(offset=0x2000, addr=0x02002000, pages=[(REGION_MAINRAM, 5)])
    take_changes()
    assert lib.aot_cache_invalidate_bytes(REGION_MAINRAM, 0x3000, 1) == 0
    assert lib.aot_cache_page_generation(REGION_MAINRAM, 5) == 0
    assert lookup(offset=0x2000, addr=0x02002000) != 0
    assert lib.aot_cache_page_generation(REGION_MAINRAM, 6) == 0


def test_miss_entries_expire_on_page_write_and_flush():
    reset()
    insert_miss(offset=0x8000, addr=0x02008000, pages=[(REGION_MAINRAM, 8)])
    assert is_miss(offset=0x8000, addr=0x02008000)
    assert lib.aot_cache_miss_count() == 1
    # A write to a different page leaves the miss valid.
    assert lib.aot_cache_invalidate_bytes(REGION_MAINRAM, 0x9000, 1) == 0
    assert is_miss(offset=0x8000, addr=0x02008000)
    # A write to the same page drops the miss.
    assert lib.aot_cache_invalidate_bytes(REGION_MAINRAM, 0x8000, 1) == 1
    assert not is_miss(offset=0x8000, addr=0x02008000)
    assert lib.aot_cache_miss_count() == 0
    # Flush also clears misses.
    insert_miss(offset=0x8000, addr=0x02008000, pages=[(REGION_MAINRAM, 8)])
    assert is_miss(offset=0x8000, addr=0x02008000)
    lib.aot_cache_flush_all()
    assert lib.aot_cache_miss_count() == 0
    assert not is_miss(offset=0x8000, addr=0x02008000)


def test_miss_caching_does_not_duplicate_supported_block():
    reset()
    a = insert(offset=0x2000, addr=0x02002000, pages=[(REGION_MAINRAM, 5)])
    insert_miss(offset=0x2000, addr=0x02002000, pages=[(REGION_MAINRAM, 5)])
    assert not is_miss(offset=0x2000, addr=0x02002000)
    assert lib.aot_cache_miss_count() == 0
    # Inserting a supported block clears an existing miss with the same key.
    reset()
    insert_miss(offset=0x2000, addr=0x02002000, pages=[(REGION_MAINRAM, 5)])
    assert is_miss(offset=0x2000, addr=0x02002000)
    a = insert(offset=0x2000, addr=0x02002000, pages=[(REGION_MAINRAM, 5)])
    assert a != 0
    assert not is_miss(offset=0x2000, addr=0x02002000)
    assert lookup(offset=0x2000, addr=0x02002000) == a


def test_lru_eviction_by_block_limit():
    reset((2, 1 << 20, 16))
    a = insert(offset=0x1000, addr=0x02001000, pages=[(REGION_MAINRAM, 1)])
    b = insert(offset=0x2000, addr=0x02002000, pages=[(REGION_MAINRAM, 2)])
    take_changes()
    # Touch A so B is the least-recently-used entry.
    assert lookup(offset=0x1000, addr=0x02001000) == a
    c = insert(offset=0x3000, addr=0x02003000, pages=[(REGION_MAINRAM, 3)])
    assert c != 0
    assert lib.aot_cache_block_count() == 2
    assert lib.aot_cache_byte_count() == 2 * PAGE
    assert lookup(offset=0x1000, addr=0x02001000) == a
    assert lookup(offset=0x3000, addr=0x02003000) == c
    assert lookup(offset=0x2000, addr=0x02002000) == 0
    assert lib.aot_cache_stat_evictions() == 1
    assert b in released_ids() and a not in released_ids() and c not in released_ids()
    changes = take_changes()
    assert (REGION_MAINRAM, 2, False) in changes, changes
    assert not lib.aot_cache_page_pinned(REGION_MAINRAM, 2 * PAGE, PAGE)
    assert lib.aot_cache_page_pinned(REGION_MAINRAM, 1 * PAGE, PAGE)
    assert lib.aot_cache_page_pinned(REGION_MAINRAM, 3 * PAGE, PAGE)


def test_byte_budget_eviction_and_rejection():
    reset((64, 2 * PAGE, 16))
    a = insert(offset=0x1000, addr=0x02001000, pages=[(REGION_MAINRAM, 1)], cost=PAGE)
    b = insert(offset=0x2000, addr=0x02002000, pages=[(REGION_MAINRAM, 2)], cost=PAGE)
    assert lib.aot_cache_byte_count() == 2 * PAGE
    c = insert(offset=0x3000, addr=0x02003000, pages=[(REGION_MAINRAM, 3)], cost=PAGE)
    assert c != 0
    assert lib.aot_cache_byte_count() == 2 * PAGE
    assert lib.aot_cache_block_count() == 2
    # a was the LRU entry and was evicted to make room for c.
    assert released_ids() == [a], released_ids()
    # An entry larger than the whole byte budget is rejected and its payload freed.
    huge = insert(offset=0x4000, addr=0x02004000, pages=[(REGION_MAINRAM, 4)], cost=3 * PAGE)
    assert huge == 0
    assert lib.aot_cache_block_count() == 2
    assert released_ids() == [a, 4], released_ids()  # a evicted + rejected payload freed
    assert b not in released_ids() and c not in released_ids()
    assert lib.aot_cache_byte_count() == 2 * PAGE
    # Shrinking the byte budget evicts least-recently-used entries until it fits.
    lib.aot_cache_set_limits(64, PAGE + PAGE // 2, 16)
    assert lib.aot_cache_block_count() == 1
    assert lib.aot_cache_byte_count() == PAGE
    assert lookup(offset=0x3000, addr=0x02003000) == c
    assert lookup(offset=0x2000, addr=0x02002000) == 0
    changes = take_changes()
    assert (REGION_MAINRAM, 2, False) in changes, changes


def test_eviction_releases_only_after_holder_drops():
    reset((2, 1 << 20, 16))
    a = insert(offset=0x1000, addr=0x02001000, pages=[(REGION_MAINRAM, 1)])
    b = insert(offset=0x2000, addr=0x02002000, pages=[(REGION_MAINRAM, 2)])
    handle = lookup_handle(offset=0x1000, addr=0x02001000)
    assert handle
    assert lib.aot_cache_handle_payload(handle) == a
    # Invalidate A's page while the caller still "executes" it: payload must stay alive.
    lib.aot_cache_invalidate_bytes(REGION_MAINRAM, 0x1000, 1)
    assert lookup(offset=0x1000, addr=0x02001000) == 0
    assert lib.aot_cache_handle_payload(handle) == a
    assert a not in released_ids(), released_ids()
    # Dropping the caller reference frees the payload exactly once.
    lib.aot_cache_handle_release(handle)
    assert a in released_ids()
    assert released_ids().count(a) == 1
    # Evicting B also releases it (no external holder).
    c = insert(offset=0x3000, addr=0x02003000, pages=[(REGION_MAINRAM, 3)])
    lib.aot_cache_flush_all()
    assert lib.aot_cache_block_count() == 0
    assert b in released_ids() and c in released_ids()


def test_pin_query_range_and_transitions():
    reset()
    a = insert(offset=0x5000, addr=0x02005000, pages=[(REGION_MAINRAM, 5)])
    changes = take_changes()
    assert changes == [(REGION_MAINRAM, 5, True)], changes
    # 4 KiB range queries.
    assert lib.aot_cache_page_pinned(REGION_MAINRAM, 5 * PAGE, PAGE)
    assert not lib.aot_cache_page_pinned(REGION_MAINRAM, 4 * PAGE, PAGE)
    assert not lib.aot_cache_page_pinned(REGION_MAINRAM, 6 * PAGE, PAGE)
    # 16 KiB host-page range query covering pages 4..7 is pinned via page 5.
    assert lib.aot_cache_page_pinned(REGION_MAINRAM, 4 * PAGE, 4 * PAGE)
    # Range covering pages 6..9 is not pinned.
    assert not lib.aot_cache_page_pinned(REGION_MAINRAM, 6 * PAGE, 4 * PAGE)
    # Different region is not pinned.
    assert not lib.aot_cache_page_pinned(REGION_SHARED, 5 * PAGE, PAGE)
    # Zero-size query is never pinned.
    assert not lib.aot_cache_page_pinned(REGION_MAINRAM, 5 * PAGE, 0)
    # Taking changes drains them.
    assert take_changes() == []
    # Invalidate -> single unpin transition.
    lib.aot_cache_invalidate_bytes(REGION_MAINRAM, 0x5000, 1)
    assert take_changes() == [(REGION_MAINRAM, 5, False)]
    assert not lib.aot_cache_page_pinned(REGION_MAINRAM, 5 * PAGE, PAGE)
    assert a not in []  # keep a referenced


def test_multiple_entries_same_page_single_pin_transition():
    reset()
    a = insert(offset=0x5000, addr=0x02005000, thumb=0, pages=[(REGION_MAINRAM, 5)])
    b = insert(offset=0x5000, addr=0x02005000, thumb=1, pages=[(REGION_MAINRAM, 5)])
    assert a != b and a and b
    changes = take_changes()
    assert changes == [(REGION_MAINRAM, 5, True)], changes  # 0->1 only once
    # Duplicate pages in one entry are normalised to one pin.
    c = insert(offset=0x5100, addr=0x02005100, pages=[(REGION_MAINRAM, 5), (REGION_MAINRAM, 5)])
    assert c != 0
    assert take_changes() == []
    # A single page write drops every entry covering the page with one unpin.
    lib.aot_cache_invalidate_bytes(REGION_MAINRAM, 0x5000, 1)
    assert lib.aot_cache_block_count() == 0
    changes = take_changes()
    assert changes == [(REGION_MAINRAM, 5, False)], changes
    assert sorted(released_ids()) == sorted([a, b, c])
    assert not lib.aot_cache_page_pinned(REGION_MAINRAM, 5 * PAGE, 0x1000)


def test_duplicate_pages_normalised_single_page():
    reset()
    a = insert(offset=0x5000, addr=0x02005000, pages=[(REGION_MAINRAM, 5), (REGION_MAINRAM, 5)])
    assert a != 0
    take_changes()
    assert lib.aot_cache_page_pinned(REGION_MAINRAM, 5 * PAGE, PAGE)
    # Only one unpin transition even though the entry listed the page twice.
    assert lib.aot_cache_invalidate_bytes(REGION_MAINRAM, 0x5000, 1) == 1
    assert take_changes() == [(REGION_MAINRAM, 5, False)]


def test_region_invalidation_and_flush():
    reset()
    mr = insert(region=REGION_MAINRAM, offset=0x5000, addr=0x02005000, pages=[(REGION_MAINRAM, 5)])
    sw = insert(region=REGION_SHARED, offset=0x5000, addr=0x03005000, pages=[(REGION_SHARED, 5)])
    itcm = insert(region=REGION_ITCM, offset=0x1000, addr=0x00001000, pages=[(REGION_ITCM, 1)])
    take_changes()
    assert lib.aot_cache_invalidate_region(REGION_MAINRAM) == 1
    assert lookup(region=REGION_MAINRAM, offset=0x5000, addr=0x02005000) == 0
    assert lookup(region=REGION_SHARED, offset=0x5000, addr=0x03005000) == sw
    assert lookup(region=REGION_ITCM, offset=0x1000, addr=0x00001000) == itcm
    assert released_ids() == [mr]
    changes = take_changes()
    assert changes == [(REGION_MAINRAM, 5, False)], changes
    # Page generation is bumped even though the page has no entries now.
    assert lib.aot_cache_page_generation(REGION_MAINRAM, 5) == 1
    # InvalidateRegion with nothing cached returns false.
    assert lib.aot_cache_invalidate_region(REGION_MAINRAM) == 0

    # FlushAll clears everything and unpins all remaining pages.
    assert lib.aot_cache_flush_all() == 1
    assert lib.aot_cache_block_count() == 0
    assert lib.aot_cache_byte_count() == 0
    assert lib.aot_cache_miss_count() == 0
    assert lookup(region=REGION_SHARED, offset=0x5000, addr=0x03005000) == 0
    assert lookup(region=REGION_ITCM, offset=0x1000, addr=0x00001000) == 0
    changes = take_changes()
    assert sorted(changes) == sorted([(REGION_SHARED, 5, False), (REGION_ITCM, 1, False)]), changes
    # Flushing an empty cache does nothing.
    assert lib.aot_cache_flush_all() == 0


def test_flush_then_reinsert_uses_new_epoch_and_clean_generations():
    reset()
    a = insert(offset=0x5000, addr=0x02005000, pages=[(REGION_MAINRAM, 5)])
    take_changes()
    lib.aot_cache_flush_all()
    take_changes()
    assert lib.aot_cache_page_generation(REGION_MAINRAM, 5) == 0
    b = insert(offset=0x5000, addr=0x02005000, pages=[(REGION_MAINRAM, 5)])
    assert b != 0 and b != a
    assert lookup(offset=0x5000, addr=0x02005000) == b
    assert take_changes() == [(REGION_MAINRAM, 5, True)]


def test_stale_entry_detection_via_generation_mismatch():
    reset()
    a = insert(offset=0x5000, addr=0x02005000, pages=[(REGION_MAINRAM, 5)])
    assert lookup(offset=0x5000, addr=0x02005000) == a
    # invalidate_bytes already removes the entry; a subsequent lookup must miss
    # and not report a hit (this is the per-execution fast path).
    lib.aot_cache_invalidate_bytes(REGION_MAINRAM, 0x5000, 1)
    before_hits = lib.aot_cache_stat_hits()
    assert lookup(offset=0x5000, addr=0x02005000) == 0
    assert lib.aot_cache_stat_hits() == before_hits
    assert lib.aot_cache_block_count() == 0


def test_miss_lru_bounded():
    reset((64, 1 << 20, 2))
    for i in range(3):
        insert_miss(offset=(0x1000 * (i + 1)), addr=0x02001000 + 0x1000 * i,
                    pages=[(REGION_MAINRAM, i + 1)])
    assert lib.aot_cache_miss_count() == 2
    assert lib.aot_cache_stat_miss_evictions() == 1
    assert not is_miss(offset=0x1000, addr=0x02001000)
    assert is_miss(offset=0x2000, addr=0x02002000)
    assert is_miss(offset=0x3000, addr=0x02003000)


def test_insert_replaces_same_key_without_double_count():
    reset()
    a = insert(offset=0x2000, addr=0x02002000, pages=[(REGION_MAINRAM, 5)], cost=PAGE)
    take_changes()
    b = insert(offset=0x2000, addr=0x02002000, pages=[(REGION_MAINRAM, 5)], cost=PAGE)
    assert a != b and b != 0
    assert lib.aot_cache_block_count() == 1
    assert lib.aot_cache_byte_count() == PAGE
    assert lookup(offset=0x2000, addr=0x02002000) == b
    assert released_ids() == [a]
    # Replacement is a pin drop followed by a pin (the runtime reconciles both
    # idempotently; no window exists where a block can execute).
    changes = take_changes()
    assert changes == [(REGION_MAINRAM, 5, False), (REGION_MAINRAM, 5, True)], changes


def main():
    tests = [(name, fn) for name, fn in sorted(globals().items())
             if name.startswith("test_") and callable(fn)]
    failed = 0
    for name, fn in tests:
        try:
            fn()
            print(f"PASS {name}")
        except Exception as exc:  # noqa: BLE001
            failed += 1
            print(f"FAIL {name}: {type(exc).__name__}: {exc}")
    print(f"\n{len(tests) - failed}/{len(tests)} cache tests passed")
    if failed:
        sys.exit(1)


if __name__ == "__main__":
    main()
