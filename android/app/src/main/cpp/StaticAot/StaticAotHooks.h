// Flip Native - hooks between the melonDS core and the Static AOT cache.
//
// Included by the patched core files (ARMJIT.h / ARMJIT.cpp /
// ARMJIT_Memory.cpp). The signal functions are implemented in
// StaticAotRuntime.cpp; they are cheap no-ops while the static cache is empty
// (which is the case whenever Static Core is disabled, so the default-off JIT
// path is unaffected).
//
// See StaticAotCache.h for the page-generation / pinning scheme these hooks
// drive.

#pragma once

#include <cstdint>

namespace flip::staticaot {

// Called from ARMJIT::CheckAndInvalidate<num, region> before the JIT Code-bit
// test for every guest write, DMA write or CP15 TCM write into a code region.
// `region` is melonDS::ARMJIT_Memory::memregion_*, `localAddr` is the
// localized address ((region << 27) | offset). Invalidates every static
// block/miss on the touched code page so the next dispatch recompiles it.
void NotifyCodeWrite(uint32_t cpuNum, uint32_t region, uint32_t localAddr) noexcept;

// Called at the top of ARMJIT::InvalidateByAddr.
void NotifyJitInvalidateByAddr(uint32_t localAddr) noexcept;

// Called by ARMJIT::CheckAndInvalidateITCM / CheckAndInvalidateWVRAM.
void NotifyJitInvalidateRegion(uint32_t region) noexcept;

// Called at the end of ARMJIT::ResetBlockCache (JIT.Reset / savestate loads /
// JIT option changes).
void NotifyJitCacheReset() noexcept;

// Query used by the core's code-page write-protection bookkeeping
// (ReconcileCodeProtection, CompileBlock, InvalidateByAddr, MapAtAddress):
// true when the static cache holds at least one supported block on any
// logical code page covering [offset, offset + size) of `region`.
bool IsCodePagePinned(uint32_t region, uint32_t offset, uint32_t size) noexcept;

} // namespace flip::staticaot
