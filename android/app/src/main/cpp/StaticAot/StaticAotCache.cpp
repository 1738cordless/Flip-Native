// Flip Native - Static AOT block cache bookkeeping. See StaticAotCache.h.

#include "StaticAotCache.h"

namespace flip::staticaot {
namespace {

inline uint64_t SplitMix64(uint64_t x) {
    x += 0x9E3779B97F4A7C15ull;
    x = (x ^ (x >> 30)) * 0xBF58476D1CE4E5B9ull;
    x = (x ^ (x >> 27)) * 0x94D049BB133111EBull;
    return x ^ (x >> 31);
}

BlockPages NormalisePages(const BlockPages& in) {
    BlockPages out;
    if (in.count == 0 || in.count > kMaxBlockPages) {
        out.count = 0;
        return out;
    }
    for (uint32_t i = 0; i < in.count; ++i) {
        bool dup = false;
        for (uint32_t j = 0; j < out.count; ++j) {
            if (out.pages[j] == in.pages[i]) {
                dup = true;
                break;
            }
        }
        if (!dup) out.pages[out.count++] = in.pages[i];
    }
    return out;
}

} // namespace

size_t BlockKeyHash::operator()(const BlockKey& k) const noexcept {
    uint64_t h = 0x243F6A8885A308D3ull;
    h ^= SplitMix64(static_cast<uint64_t>(k.cpuNum) + 0x9E3779B97F4A7C15ull);
    h ^= SplitMix64(static_cast<uint64_t>(k.region) + 0x517CC1B727220A95ull);
    h ^= SplitMix64(static_cast<uint64_t>(k.offset) * 0x9E3779B97F4A7C15ull);
    h ^= SplitMix64(static_cast<uint64_t>(k.addr) * 0xC2B2AE3D27D4EB4Full);
    h ^= SplitMix64(static_cast<uint64_t>(k.thumb) + 0x165667B19E3779F9ull);
    return static_cast<size_t>(SplitMix64(h));
}

size_t PageIdHash::operator()(const PageId& p) const noexcept {
    uint64_t h = (static_cast<uint64_t>(p.region) << 32) | static_cast<uint64_t>(p.page);
    return static_cast<size_t>(SplitMix64(h ^ 0xD1B54A32D192ED03ull));
}

BlockCache::BlockCache(CacheLimits limits) : limits_(limits) {}

void BlockCache::SetLimits(CacheLimits limits) {
    limits_ = limits;
    EvictToBudget();
}

BlockCache::PageState& BlockCache::EnsurePage(const PageId& pid) {
    return pages_[pid];
}

void BlockCache::EraseEntry(EntryMap::iterator it, bool eviction) {
    std::shared_ptr<CacheEntry> entry = it->second->second;
    for (uint32_t i = 0; i < entry->pages.count; ++i) {
        const PageId& pid = entry->pages.pages[i];
        auto pit = pages_.find(pid);
        if (pit == pages_.end()) continue;
        PageState& ps = pit->second;
        for (size_t n = 0; n < ps.entries.size(); ++n) {
            if (ps.entries[n] == entry->key) {
                ps.entries.erase(ps.entries.begin() + static_cast<std::ptrdiff_t>(n));
                break;
            }
        }
        if (ps.pinCount > 0) {
            ps.pinCount--;
            if (ps.pinCount == 0) pageChanges_.push_back({pid.region, pid.page, false});
        }
        // The page state (and its generation) is kept even when empty so
        // generations stay monotonic for any page that has held code.
    }
    if (bytes_ >= entry->cost) bytes_ -= entry->cost;
    else bytes_ = 0;
    lru_.erase(it->second);
    entries_.erase(it);
    if (eviction) stats_.evictions++;
    // `entry` is the last reference unless a caller is executing it; the
    // payload is released only when that last reference drops.
}

void BlockCache::EraseMiss(MissMap::iterator it) {
    const BlockKey key = it->first;
    const BlockPages pages = it->second->second.pages;
    for (uint32_t i = 0; i < pages.count; ++i) {
        const PageId& pid = pages.pages[i];
        auto pit = pages_.find(pid);
        if (pit == pages_.end()) continue;
        PageState& ps = pit->second;
        for (size_t n = 0; n < ps.misses.size(); ++n) {
            if (ps.misses[n] == key) {
                ps.misses.erase(ps.misses.begin() + static_cast<std::ptrdiff_t>(n));
                break;
            }
        }
    }
    missLru_.erase(it->second);
    misses_.erase(it);
}

void BlockCache::EvictToBudget() {
    while (!lru_.empty() &&
           (entries_.size() > limits_.maxBlocks || bytes_ > limits_.maxBytes)) {
        auto front = lru_.begin();
        auto eit = entries_.find(front->first);
        if (eit == entries_.end()) {
            lru_.erase(front);
            continue;
        }
        EraseEntry(eit, true);
    }
    while (!missLru_.empty() && misses_.size() > limits_.maxMisses) {
        EvictOldestMiss();
    }
}

void BlockCache::EvictOldestMiss() {
    if (missLru_.empty()) return;
    auto mit = misses_.find(missLru_.front().first);
    if (mit == misses_.end()) {
        missLru_.pop_front();
        return;
    }
    stats_.missEvictions++;
    EraseMiss(mit);
}

std::shared_ptr<CacheEntry> BlockCache::Find(const BlockKey& key) {
    stats_.lookups++;
    auto it = entries_.find(key);
    if (it == entries_.end()) return nullptr;

    std::shared_ptr<CacheEntry> entry = it->second->second;
    bool valid = (entry->epoch == epoch_);
    for (uint32_t i = 0; valid && i < entry->pages.count; ++i) {
        const PageId& pid = entry->pages.pages[i];
        auto pit = pages_.find(pid);
        if (pit == pages_.end() || pit->second.generation != entry->pageGens[i]) valid = false;
    }
    if (!valid) {
        stats_.staleEvictions++;
        stats_.invalidations++;
        EraseEntry(it, false);
        return nullptr;
    }

    lru_.splice(lru_.end(), lru_, it->second);
    entry->lastUse = ++tick_;
    stats_.hits++;
    return entry;
}

bool BlockCache::IsMiss(const BlockKey& key) {
    auto it = misses_.find(key);
    if (it == misses_.end()) return false;
    const MissInfo& info = it->second->second;
    bool valid = (info.epoch == epoch_);
    for (uint32_t i = 0; valid && i < info.pages.count; ++i) {
        const PageId& pid = info.pages.pages[i];
        auto pit = pages_.find(pid);
        if (pit == pages_.end() || pit->second.generation != info.gens[i]) valid = false;
    }
    if (!valid) {
        EraseMiss(it);
        return false;
    }
    missLru_.splice(missLru_.end(), missLru_, it->second);
    return true;
}

bool BlockCache::Insert(std::shared_ptr<CacheEntry> entry) {
    if (!entry) return false;
    const BlockPages pages = NormalisePages(entry->pages);
    if (pages.count == 0) return false;
    if (limits_.maxBlocks == 0) return false;
    if (entry->cost > limits_.maxBytes) return false;

    entry->pages = pages;

    // Replacing an existing key is not an eviction.
    auto existing = entries_.find(entry->key);
    if (existing != entries_.end()) EraseEntry(existing, false);
    auto existingMiss = misses_.find(entry->key);
    if (existingMiss != misses_.end()) EraseMiss(existingMiss);

    while (!lru_.empty() &&
           (entries_.size() + 1 > limits_.maxBlocks ||
            bytes_ + entry->cost > limits_.maxBytes)) {
        auto front = lru_.begin();
        auto eit = entries_.find(front->first);
        if (eit == entries_.end()) {
            lru_.erase(front);
            continue;
        }
        EraseEntry(eit, true);
    }

    entry->epoch = epoch_;
    for (uint32_t i = 0; i < entry->pages.count; ++i) {
        PageState& ps = EnsurePage(entry->pages.pages[i]);
        entry->pageGens[i] = ps.generation;
    }

    entry->lastUse = ++tick_;
    lru_.push_back({entry->key, entry});
    auto pos = lru_.end();
    --pos;
    entries_.emplace(entry->key, pos);
    bytes_ += entry->cost;

    for (uint32_t i = 0; i < entry->pages.count; ++i) {
        const PageId& pid = entry->pages.pages[i];
        PageState& ps = EnsurePage(pid);
        ps.entries.push_back(entry->key);
        if (ps.pinCount == 0) pageChanges_.push_back({pid.region, pid.page, true});
        ps.pinCount++;
    }
    return true;
}

void BlockCache::InsertMiss(const BlockKey& key, const BlockPages& pagesIn) {
    const BlockPages pages = NormalisePages(pagesIn);
    if (pages.count == 0) return;
    if (limits_.maxMisses == 0) return;
    if (entries_.find(key) != entries_.end()) return;

    auto existing = misses_.find(key);
    if (existing != misses_.end()) EraseMiss(existing);

    while (!missLru_.empty() && misses_.size() + 1 > limits_.maxMisses) {
        auto front = missLru_.begin();
        auto mit = misses_.find(front->first);
        if (mit == misses_.end()) {
            missLru_.erase(front);
            continue;
        }
        stats_.missEvictions++;
        EraseMiss(mit);
    }

    MissInfo info;
    info.pages = pages;
    info.epoch = epoch_;
    for (uint32_t i = 0; i < pages.count; ++i) {
        PageState& ps = EnsurePage(pages.pages[i]);
        info.gens[i] = ps.generation;
        ps.misses.push_back(key);
    }
    missLru_.push_back({key, info});
    auto pos = missLru_.end();
    --pos;
    misses_.emplace(key, pos);
}

bool BlockCache::InvalidateBytes(uint32_t region, uint32_t offset, uint32_t size) {
    if (size == 0) return false;
    const uint64_t first = offset >> kCodePageShift;
    const uint64_t last = (static_cast<uint64_t>(offset) + size - 1) >> kCodePageShift;
    if (last > 0xFFFFFFFFull) return InvalidateRegion(region);

    bool changed = false;
    std::vector<BlockKey> entryKeys;
    std::vector<BlockKey> missKeys;
    for (uint64_t p = first; p <= last; ++p) {
        auto it = pages_.find(PageId{region, static_cast<uint32_t>(p)});
        if (it == pages_.end()) continue;
        PageState& ps = it->second;
        ps.generation++;
        if (ps.entries.empty() && ps.misses.empty()) continue;
        changed = true;
        entryKeys.insert(entryKeys.end(), ps.entries.begin(), ps.entries.end());
        missKeys.insert(missKeys.end(), ps.misses.begin(), ps.misses.end());
    }
    for (const BlockKey& k : entryKeys) {
        auto eit = entries_.find(k);
        if (eit != entries_.end()) EraseEntry(eit, false);
    }
    for (const BlockKey& k : missKeys) {
        auto mit = misses_.find(k);
        if (mit != misses_.end()) EraseMiss(mit);
    }
    if (changed) stats_.invalidations++;
    return changed;
}

bool BlockCache::InvalidateRegion(uint32_t region) {
    bool changed = false;
    std::vector<BlockKey> entryKeys;
    std::vector<BlockKey> missKeys;
    for (auto& kv : pages_) {
        if (kv.first.region != region) continue;
        kv.second.generation++;
        if (kv.second.entries.empty() && kv.second.misses.empty()) continue;
        changed = true;
        entryKeys.insert(entryKeys.end(), kv.second.entries.begin(), kv.second.entries.end());
        missKeys.insert(missKeys.end(), kv.second.misses.begin(), kv.second.misses.end());
    }
    for (const BlockKey& k : entryKeys) {
        auto eit = entries_.find(k);
        if (eit != entries_.end()) EraseEntry(eit, false);
    }
    for (const BlockKey& k : missKeys) {
        auto mit = misses_.find(k);
        if (mit != misses_.end()) EraseMiss(mit);
    }
    if (changed) stats_.invalidations++;
    return changed;
}

bool BlockCache::FlushAll() {
    const bool any = !entries_.empty() || !misses_.empty();
    epoch_++;
    if (epoch_ == 0) epoch_ = 1;

    for (const auto& kv : pages_) {
        if (kv.second.pinCount > 0) {
            pageChanges_.push_back({kv.first.region, kv.first.page, false});
        }
    }
    entries_.clear();
    lru_.clear();
    misses_.clear();
    missLru_.clear();
    pages_.clear();
    bytes_ = 0;
    if (any) stats_.invalidations++;
    return any;
}

bool BlockCache::IsPagePinned(uint32_t region, uint32_t offset, uint32_t size) const {
    if (size == 0) return false;
    const uint64_t first = offset >> kCodePageShift;
    const uint64_t last = (static_cast<uint64_t>(offset) + size - 1) >> kCodePageShift;
    for (uint64_t p = first; p <= last && p <= 0xFFFFFFFFull; ++p) {
        auto it = pages_.find(PageId{region, static_cast<uint32_t>(p)});
        if (it != pages_.end() && it->second.pinCount > 0) return true;
    }
    return false;
}

std::vector<PageChange> BlockCache::TakePageChanges() {
    std::vector<PageChange> out;
    out.swap(pageChanges_);
    return out;
}

uint32_t BlockCache::PageGeneration(uint32_t region, uint32_t page) const {
    auto it = pages_.find(PageId{region, page});
    return it == pages_.end() ? 0u : it->second.generation;
}

} // namespace flip::staticaot
