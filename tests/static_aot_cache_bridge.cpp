// Host test bridge for StaticAotCache (pure C++ cache bookkeeping module).
// Exposes the cache through a small C ABI so tests/test_static_aot_cache.py can
// exercise lookup, page-generation invalidation, eviction, pin transitions and
// deferred payload release with ctypes.

#include <cstdint>
#include <memory>
#include <new>
#include <vector>

#include "StaticAot/StaticAotCache.h"

namespace {

using flip::staticaot::BlockCache;
using flip::staticaot::BlockKey;
using flip::staticaot::BlockPages;
using flip::staticaot::CacheEntry;
using flip::staticaot::CacheLimits;
using flip::staticaot::PageChange;
using flip::staticaot::PageId;

BlockCache* gCache = nullptr;
std::vector<uint32_t> gReleasedIds;
uint32_t gNextPayloadId = 1;

struct TestPayload {
    uint32_t id;
};

void TestRelease(void* raw) {
    auto* p = static_cast<TestPayload*>(raw);
    if (!p) return;
    gReleasedIds.push_back(p->id);
    delete p;
}

BlockKey MakeKey(uint32_t cpu, uint32_t region, uint32_t offset, uint32_t addr, int thumb) {
    BlockKey k;
    k.cpuNum = cpu;
    k.region = region;
    k.offset = offset;
    k.addr = addr;
    k.thumb = thumb ? 1u : 0u;
    return k;
}

BlockPages MakePages(uint32_t count, const uint32_t* regions, const uint32_t* pages) {
    BlockPages bp;
    if (count > flip::staticaot::kMaxBlockPages) count = flip::staticaot::kMaxBlockPages;
    bp.count = count;
    for (uint32_t i = 0; i < count; ++i) {
        bp.pages[i] = PageId{regions[i], pages[i]};
    }
    return bp;
}

} // namespace

extern "C" {

void aot_cache_reset(uint32_t maxBlocks, uint32_t maxBytes, uint32_t maxMisses) {
    delete gCache;
    CacheLimits limits;
    limits.maxBlocks = maxBlocks;
    limits.maxBytes = maxBytes;
    limits.maxMisses = maxMisses;
    gCache = new BlockCache(limits);
    gReleasedIds.clear();
    gNextPayloadId = 1;
}

uint32_t aot_cache_insert(uint32_t cpu, uint32_t region, uint32_t offset, uint32_t addr, int thumb,
                          uint32_t bytesConsumed, uint32_t instrCount, uint32_t cost,
                          uint32_t pageCount, const uint32_t* pageRegions, const uint32_t* pageIds) {
    if (!gCache) return 0;
    auto entry = std::make_shared<CacheEntry>();
    entry->key = MakeKey(cpu, region, offset, addr, thumb);
    entry->pages = MakePages(pageCount, pageRegions, pageIds);
    entry->bytesConsumed = bytesConsumed;
    entry->instrCount = instrCount;
    entry->cost = cost;
    const uint32_t id = gNextPayloadId++;
    entry->payload = new TestPayload{id};
    entry->release = &TestRelease;
    if (!gCache->Insert(entry)) return 0;
    return id;
}

uint64_t aot_cache_lookup_handle(uint32_t cpu, uint32_t region, uint32_t offset, uint32_t addr,
                                 int thumb) {
    if (!gCache) return 0;
    auto entry = gCache->Find(MakeKey(cpu, region, offset, addr, thumb));
    if (!entry) return 0;
    auto* holder = new std::shared_ptr<CacheEntry>(entry);
    return reinterpret_cast<uint64_t>(holder);
}

uint32_t aot_cache_handle_payload(uint64_t handle) {
    if (!handle) return 0;
    auto* holder = reinterpret_cast<std::shared_ptr<CacheEntry>*>(handle);
    if (!*holder || !(*holder)->payload) return 0;
    return static_cast<TestPayload*>((*holder)->payload)->id;
}

void aot_cache_handle_release(uint64_t handle) {
    if (!handle) return;
    delete reinterpret_cast<std::shared_ptr<CacheEntry>*>(handle);
}

void aot_cache_insert_miss(uint32_t cpu, uint32_t region, uint32_t offset, uint32_t addr, int thumb,
                           uint32_t pageCount, const uint32_t* pageRegions, const uint32_t* pageIds) {
    if (!gCache) return;
    gCache->InsertMiss(MakeKey(cpu, region, offset, addr, thumb),
                       MakePages(pageCount, pageRegions, pageIds));
}

int aot_cache_is_miss(uint32_t cpu, uint32_t region, uint32_t offset, uint32_t addr, int thumb) {
    if (!gCache) return 0;
    return gCache->IsMiss(MakeKey(cpu, region, offset, addr, thumb)) ? 1 : 0;
}

int aot_cache_invalidate_bytes(uint32_t region, uint32_t offset, uint32_t size) {
    if (!gCache) return 0;
    return gCache->InvalidateBytes(region, offset, size) ? 1 : 0;
}

int aot_cache_invalidate_region(uint32_t region) {
    if (!gCache) return 0;
    return gCache->InvalidateRegion(region) ? 1 : 0;
}

void aot_cache_set_limits(uint32_t maxBlocks, uint32_t maxBytes, uint32_t maxMisses) {
    if (!gCache) return;
    CacheLimits limits;
    limits.maxBlocks = maxBlocks;
    limits.maxBytes = maxBytes;
    limits.maxMisses = maxMisses;
    gCache->SetLimits(limits);
}

int aot_cache_flush_all() {
    if (!gCache) return 0;
    return gCache->FlushAll() ? 1 : 0;
}

int aot_cache_page_pinned(uint32_t region, uint32_t offset, uint32_t size) {
    if (!gCache) return 0;
    return gCache->IsPagePinned(region, offset, size) ? 1 : 0;
}

uint32_t aot_cache_page_changes(uint32_t* outRegion, uint32_t* outPage, uint32_t* outPinned,
                                uint32_t max) {
    if (!gCache || !outRegion || !outPage || !outPinned) return 0;
    std::vector<PageChange> changes = gCache->TakePageChanges();
    uint32_t n = 0;
    for (const PageChange& c : changes) {
        if (n >= max) {
            // Keep taking the rest out of the queue; tests use large enough caps.
            break;
        }
        outRegion[n] = c.region;
        outPage[n] = c.page;
        outPinned[n] = c.pinned ? 1u : 0u;
        n++;
    }
    return n;
}

uint32_t aot_cache_block_count() {
    return gCache ? static_cast<uint32_t>(gCache->BlockCount()) : 0;
}

uint32_t aot_cache_byte_count() {
    return gCache ? static_cast<uint32_t>(gCache->ByteCount()) : 0;
}

uint32_t aot_cache_miss_count() {
    return gCache ? static_cast<uint32_t>(gCache->MissCount()) : 0;
}

uint32_t aot_cache_page_generation(uint32_t region, uint32_t page) {
    return gCache ? gCache->PageGeneration(region, page) : 0;
}

uint64_t aot_cache_stat_lookups() {
    return gCache ? gCache->GetStats().lookups : 0;
}

uint64_t aot_cache_stat_hits() {
    return gCache ? gCache->GetStats().hits : 0;
}

uint64_t aot_cache_stat_stale() {
    return gCache ? gCache->GetStats().staleEvictions : 0;
}

uint64_t aot_cache_stat_evictions() {
    return gCache ? gCache->GetStats().evictions : 0;
}

uint64_t aot_cache_stat_miss_evictions() {
    return gCache ? gCache->GetStats().missEvictions : 0;
}

uint64_t aot_cache_stat_invalidations() {
    return gCache ? gCache->GetStats().invalidations : 0;
}

uint32_t aot_cache_released_count() {
    return static_cast<uint32_t>(gReleasedIds.size());
}

uint32_t aot_cache_released_id(uint32_t index) {
    if (index >= gReleasedIds.size()) return 0;
    return gReleasedIds[index];
}

} // extern "C"
