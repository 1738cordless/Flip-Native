// Flip Native - Static AOT block cache bookkeeping (host-testable, no core deps).
//
// Owns the bounded, eviction-capable block/miss cache for statically compiled
// AArch64 blocks. The runtime supplies the executable payload (via
// CacheEntry::payload / release) and the core hooks drive invalidation:
//
//  * Blocks are keyed by (cpuNum, mode/thumb, executable region, localized
//    physical offset, guest virtual address). The physical part captures
//    SharedWRAM/NWRAM slot identity and CP15/TCM remaps; the virtual address
//    captures mirror aliases because generated code embeds guest addresses.
//
//  * Self-modifying-code safety uses a page-generation scheme instead of a
//    per-execution raw byte comparison. Each 4 KiB logical code page carries a
//    generation counter; every block/miss records the generation of the pages
//    it covers at compile time. Any guest write (CPU/DMA/MMIO, CP15 TCM
//    loads, JIT fastmem slow-path writes) or JIT cache invalidation bumps the
//    touched pages' generations and drops every entry/miss covering them, so a
//    lookup fails immediately once the code bytes can have changed. Nothing is
//    compared per execution; a hit is a key lookup plus one counter check per
//    covered page.
//
//  * Page pinning: a page with at least one supported entry is "pinned". The
//    runtime uses pin transitions (reported through TakePageChanges) to keep
//    the JIT's fastmem write protection enabled on that page, so even JIT
//    fastmem stores that bypass the normal write path fault into the slow
//    path and invalidate through the same hooks.
//
//  * Reentrancy safety: entries are handed out as std::shared_ptr and own their
//    payload through CacheEntry::~CacheEntry. A helper call (DMA/IRQ/MMIO)
//    can invalidate or evict the block that is currently executing without
//    freeing its executable memory; the payload lives until the runner drops
//    its reference. The cache itself never calls back into the core.

#pragma once

#include <cstddef>
#include <cstdint>
#include <list>
#include <memory>
#include <unordered_map>
#include <utility>
#include <vector>

namespace flip::staticaot {

// Logical code-page granularity used for generation tracking. Independent of
// the host mmap page size (which can be 4 KiB or 16 KiB on Android).
constexpr uint32_t kCodePageShift = 12;
constexpr uint32_t kCodePageSize = 1u << kCodePageShift;

// A basic block is at most 128 guest bytes, so it spans at most two 4 KiB
// pages. Four slots also cover a block that wraps at the end of a region.
constexpr uint32_t kMaxBlockPages = 4;

// Cache key: CPU + execution mode + executable code region + localized
// physical offset + guest virtual address.
struct BlockKey {
    uint32_t cpuNum = 0;  // 0 = ARM9, 1 = ARM7
    uint32_t region = 0;  // core memregion_* executable region class
    uint32_t offset = 0;  // localized physical offset inside the region
    uint32_t addr = 0;    // guest virtual start address (pipeline PC identity)
    uint8_t thumb = 0;    // 0 = ARM, 1 = Thumb

    bool operator==(const BlockKey& o) const {
        return cpuNum == o.cpuNum && region == o.region && offset == o.offset &&
               addr == o.addr && thumb == o.thumb;
    }
};

struct BlockKeyHash {
    size_t operator()(const BlockKey& k) const noexcept;
};

// Physical code page identity.
struct PageId {
    uint32_t region = 0;
    uint32_t page = 0;  // localOffset >> kCodePageShift

    bool operator==(const PageId& o) const {
        return region == o.region && page == o.page;
    }
};

struct PageIdHash {
    size_t operator()(const PageId& p) const noexcept;
};

// Distinct physical pages covered by one block/miss.
struct BlockPages {
    uint32_t count = 0;
    PageId pages[kMaxBlockPages] {};
};

// Metadata for one cached block. The payload is opaque to the cache and is
// released by ~CacheEntry when the last shared_ptr reference is dropped, so a
// block being executed is never unmapped by an invalidation/eviction.
struct CacheEntry {
    BlockKey key {};
    BlockPages pages {};
    uint32_t pageGens[kMaxBlockPages] {};
    uint32_t epoch = 0;
    uint32_t bytesConsumed = 0;
    uint32_t instrCount = 0;
    size_t cost = 0;  // charged bytes (host executable allocation size)
    uint64_t lastUse = 0;
    void* payload = nullptr;
    void (*release)(void*) = nullptr;

    CacheEntry() = default;
    CacheEntry(const CacheEntry&) = delete;
    CacheEntry& operator=(const CacheEntry&) = delete;

    ~CacheEntry() {
        if (payload && release) release(payload);
        payload = nullptr;
    }
};

// Pin transition for one logical code page. pinned=true means the static
// cache now requires the page to stay write-protected (0 -> 1 pin);
// pinned=false means the last static block left the page (1 -> 0 pins).
struct PageChange {
    uint32_t region = 0;
    uint32_t page = 0;
    bool pinned = false;
};

struct CacheLimits {
    size_t maxBlocks;
    size_t maxBytes;
    size_t maxMisses;
};

constexpr CacheLimits kDefaultCacheLimits{8192, 16u * 1024u * 1024u, 4096};

class BlockCache {
public:
    struct Stats {
        uint64_t lookups = 0;
        uint64_t hits = 0;
        uint64_t staleEvictions = 0;
        uint64_t evictions = 0;
        uint64_t missEvictions = 0;
        uint64_t invalidations = 0;
    };

    explicit BlockCache(CacheLimits limits = kDefaultCacheLimits);

    void SetLimits(CacheLimits limits);

    // Returns a live entry and marks it most-recently-used, or returns nullptr.
    // A stale entry (global epoch or page generation mismatch) is dropped.
    std::shared_ptr<CacheEntry> Find(const BlockKey& key);

    // True when a valid negative (unsupported-block) entry exists for `key`.
    bool IsMiss(const BlockKey& key);

    // Inserts a supported entry, filling in page generations/epoch/lastUse.
    // Evicts least-recently-used entries until the block count and byte budget
    // fit. Returns false when the entry cannot fit at all (too expensive or
    // invalid page list); the caller still owns the shared_ptr in that case.
    bool Insert(std::shared_ptr<CacheEntry> entry);

    // Records that `key` is unsupported until one of its pages is written.
    void InsertMiss(const BlockKey& key, const BlockPages& pages);

    // A guest write or JIT invalidation touched [offset, offset+size) inside
    // `region`: bump generations on every touched page and drop all entries
    // and misses covering them. Returns true if anything changed (a page with
    // cached state was touched).
    bool InvalidateBytes(uint32_t region, uint32_t offset, uint32_t size);

    // Drops every entry/miss in one region and bumps its page generations.
    bool InvalidateRegion(uint32_t region);

    // Drops every entry/miss, bumps the global epoch and unpins all pages.
    bool FlushAll();

    // True when any supported entry pins any logical page inside
    // [offset, offset+size) of `region`.
    bool IsPagePinned(uint32_t region, uint32_t offset, uint32_t size) const;

    // Drains accumulated pin transitions (0->1 and 1->0) since the last call.
    std::vector<PageChange> TakePageChanges();

    size_t BlockCount() const { return entries_.size(); }
    size_t ByteCount() const { return bytes_; }
    size_t MissCount() const { return misses_.size(); }
    uint32_t PageGeneration(uint32_t region, uint32_t page) const;
    const Stats& GetStats() const { return stats_; }
    void ResetStats() { stats_ = Stats{}; }

private:
    struct MissInfo {
        BlockPages pages {};
        uint32_t gens[kMaxBlockPages] {};
        uint32_t epoch = 0;
    };

    struct PageState {
        uint32_t generation = 0;
        uint32_t pinCount = 0;
        std::vector<BlockKey> entries;  // supported entry keys covering the page
        std::vector<BlockKey> misses;   // miss keys covering the page
    };

    using EntryNode = std::pair<BlockKey, std::shared_ptr<CacheEntry>>;
    using LruList = std::list<EntryNode>;
    using EntryMap = std::unordered_map<BlockKey, LruList::iterator, BlockKeyHash>;

    using MissNode = std::pair<BlockKey, MissInfo>;
    using MissList = std::list<MissNode>;
    using MissMap = std::unordered_map<BlockKey, MissList::iterator, BlockKeyHash>;

    PageState& EnsurePage(const PageId& pid);
    void EraseEntry(EntryMap::iterator it, bool eviction);
    void EraseMiss(MissMap::iterator it);
    void EvictToBudget();
    void EvictOldestMiss();

    CacheLimits limits_;
    uint32_t epoch_ = 1;
    uint64_t tick_ = 0;
    size_t bytes_ = 0;

    LruList lru_;
    EntryMap entries_;

    MissList missLru_;
    MissMap misses_;

    std::unordered_map<PageId, PageState, PageIdHash> pages_;

    std::vector<PageChange> pageChanges_;
    Stats stats_;
};

} // namespace flip::staticaot
