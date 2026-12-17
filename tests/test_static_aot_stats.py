#!/usr/bin/env python3
"""Host verification for Phase 9: static-core diagnostics counters and fallback ratio.

Compiles the header-only StaticAotStats.h the Android runtime uses (through
tests/static_aot_stats_bridge.cpp) and checks:

  - counter outcome buckets and derived attempt totals
  - Reset clears every counter
  - fallback / unsupported / execution ratio math (zero-attempt safe, sums)
  - unknown outcome values fall into the Fallback bucket

Also compiles the real StaticAot decoder/codegen (tests/static_aot_bridge.cpp)
and runs one supported ARM block on Unicorn AArch64, while checking that a real
unsupported ARM instruction is rejected by the real codegen, feeding both
results into the stats ledger the way TryRunStaticBlock does.

Finally asserts the source wiring that host compilation cannot exercise:
  - the toggle defaults to off (runtime atomic + Android setting + model default)
  - TryRunStaticBlock returns before counting while disabled and declines to the
    JIT on unsupported/fallback outcomes
  - the patched core calls the static core only behind IsStaticAotEnabled() and
    keeps the JIT LookUpBlock path
  - JNI exposes the stats accessors and Kotlin wires them
"""
import ctypes
import math
import os
import struct
import subprocess
import sys
from pathlib import Path

from unicorn import *
from unicorn.arm64_const import *

ROOT = Path(__file__).resolve().parents[1]
CPP = ROOT / "android/app/src/main/cpp"
SCRATCH = Path(os.environ.get("TMPDIR", "E:/Hermes/profiles/coder/cache/scratch"))
STATS_DLL = SCRATCH / "flip_static_aot_stats_test.dll"
CODEGEN_DLL = SCRATCH / "flip_static_aot_stats_codegen_test.dll"

subprocess.run([
    "g++", "-std=c++17", "-shared", "-static", "-O2", "-I", str(CPP),
    str(ROOT / "tests/static_aot_stats_bridge.cpp"),
    "-o", str(STATS_DLL),
], check=True)

subprocess.run([
    "g++", "-std=c++17", "-shared", "-static", "-O2", "-I", str(CPP),
    str(ROOT / "tests/static_aot_bridge.cpp"),
    str(CPP / "StaticAot/ArmDecode.cpp"),
    str(CPP / "StaticAot/AArch64Emitter.cpp"),
    str(CPP / "StaticAot/StaticAotCodegen.cpp"),
    "-o", str(CODEGEN_DLL),
], check=True)

lib = ctypes.CDLL(str(STATS_DLL))
codegen = ctypes.CDLL(str(CODEGEN_DLL))

U64 = ctypes.c_uint64
lib.aot_stats_reset.restype = None
lib.aot_stats_reset.argtypes = []
lib.aot_stats_record_outcome.restype = None
lib.aot_stats_record_outcome.argtypes = [ctypes.c_uint32]
lib.aot_stats_record_compilation.restype = None
lib.aot_stats_record_compilation.argtypes = []
lib.aot_stats_record_memory_op.restype = None
lib.aot_stats_record_memory_op.argtypes = []
for fn_name in ("aot_stats_executions", "aot_stats_compilations", "aot_stats_attempts",
                "aot_stats_fallbacks", "aot_stats_unsupported", "aot_stats_checkpoints",
                "aot_stats_memory_ops"):
    fn = getattr(lib, fn_name)
    fn.restype = U64
    fn.argtypes = []
for fn_name in ("aot_stats_counter_execution_percent", "aot_stats_counter_fallback_percent",
                "aot_stats_counter_unsupported_percent"):
    fn = getattr(lib, fn_name)
    fn.restype = ctypes.c_double
    fn.argtypes = []
for fn_name in ("aot_stats_execution_percent", "aot_stats_fallback_percent",
                "aot_stats_unsupported_percent", "aot_stats_jit_fallback_percent"):
    fn = getattr(lib, fn_name)
    fn.restype = ctypes.c_double
    fn.argtypes = [U64, U64, U64, U64]

OUT_EXECUTED = 0
OUT_CHECKPOINT = 1
OUT_UNSUPPORTED = 2
OUT_FALLBACK = 3


def test_reset_zeroes_and_zero_attempt_ratios_are_safe():
    lib.aot_stats_reset()
    for name in ("aot_stats_executions", "aot_stats_compilations", "aot_stats_attempts",
                 "aot_stats_fallbacks", "aot_stats_unsupported", "aot_stats_checkpoints",
                 "aot_stats_memory_ops"):
        assert getattr(lib, name)() == 0, name
    for fn in (lib.aot_stats_counter_execution_percent, lib.aot_stats_counter_fallback_percent,
               lib.aot_stats_counter_unsupported_percent):
        v = fn()
        assert v == 0.0 and not math.isnan(v), v


def test_outcome_buckets_and_attempt_sum():
    lib.aot_stats_reset()
    for _ in range(5):
        lib.aot_stats_record_outcome(OUT_EXECUTED)
    for _ in range(2):
        lib.aot_stats_record_outcome(OUT_UNSUPPORTED)
    lib.aot_stats_record_outcome(OUT_FALLBACK)
    for _ in range(3):
        lib.aot_stats_record_outcome(OUT_CHECKPOINT)
    assert lib.aot_stats_executions() == 5
    assert lib.aot_stats_unsupported() == 2
    assert lib.aot_stats_fallbacks() == 1
    assert lib.aot_stats_checkpoints() == 3
    assert lib.aot_stats_attempts() == 11
    # Compilations / memory ops are independent counters, not outcomes.
    lib.aot_stats_record_compilation()
    lib.aot_stats_record_memory_op()
    lib.aot_stats_record_memory_op()
    assert lib.aot_stats_compilations() == 1
    assert lib.aot_stats_memory_ops() == 2
    assert lib.aot_stats_attempts() == 11
    # 5/11, 1/11, 2/11
    assert abs(lib.aot_stats_counter_execution_percent() - 5 * 100.0 / 11) < 1e-9
    assert abs(lib.aot_stats_counter_fallback_percent() - 1 * 100.0 / 11) < 1e-9
    assert abs(lib.aot_stats_counter_unsupported_percent() - 2 * 100.0 / 11) < 1e-9


def test_unknown_outcome_lands_in_fallback_bucket():
    lib.aot_stats_reset()
    lib.aot_stats_record_outcome(99)
    lib.aot_stats_record_outcome(OUT_FALLBACK)
    assert lib.aot_stats_fallbacks() == 2
    assert lib.aot_stats_attempts() == 2
    assert lib.aot_stats_executions() == 0
    assert lib.aot_stats_unsupported() == 0


def test_ratio_math_and_consistency():
    # 7 executed, 2 unsupported, 1 fallback, 0 checkpoint = 10 attempts
    assert abs(lib.aot_stats_execution_percent(7, 1, 2, 0) - 70.0) < 1e-9
    assert abs(lib.aot_stats_fallback_percent(7, 1, 2, 0) - 10.0) < 1e-9
    assert abs(lib.aot_stats_unsupported_percent(7, 1, 2, 0) - 20.0) < 1e-9
    # Combined JIT-routed fallback ratio = (other fallbacks + unsupported) / attempts.
    assert abs(lib.aot_stats_jit_fallback_percent(7, 1, 2, 0) - 30.0) < 1e-9
    assert lib.aot_stats_jit_fallback_percent(0, 10, 0, 0) == 100.0
    # Checkpoint dispatches are neither executions nor JIT fallbacks, so the
    # three ratios sum to less than 100% when checkpoints exist.
    total = (lib.aot_stats_execution_percent(4, 1, 1, 4)
             + lib.aot_stats_fallback_percent(4, 1, 1, 4)
             + lib.aot_stats_unsupported_percent(4, 1, 1, 4))
    assert abs(total - 60.0) < 1e-9, total
    # Pure fallback / pure execution edges.
    assert lib.aot_stats_fallback_percent(0, 10, 0, 0) == 100.0
    assert lib.aot_stats_unsupported_percent(0, 0, 10, 0) == 100.0
    assert lib.aot_stats_execution_percent(10, 0, 0, 0) == 100.0
    # Large counts stay finite and exact enough.
    big = 10 ** 15
    assert abs(lib.aot_stats_fallback_percent(big, big, 0, 0) - 50.0) < 1e-9
    assert abs(lib.aot_stats_execution_percent(big, 0, big, 0) - 50.0) < 1e-9


def test_reset_after_use():
    lib.aot_stats_reset()
    lib.aot_stats_record_outcome(OUT_EXECUTED)
    lib.aot_stats_record_compilation()
    assert lib.aot_stats_attempts() == 1
    lib.aot_stats_reset()
    assert lib.aot_stats_attempts() == 0
    assert lib.aot_stats_compilations() == 0
    assert lib.aot_stats_memory_ops() == 0
    assert lib.aot_stats_counter_fallback_percent() == 0.0


# ---------------------------------------------------------------------------
# Real codegen + Unicorn execution feeding the stats ledger
# ---------------------------------------------------------------------------

u32p = ctypes.POINTER(ctypes.c_uint32)
codegen.aot_compile_arm.restype = ctypes.c_int
codegen.aot_compile_arm.argtypes = [ctypes.c_char_p, ctypes.c_uint32, ctypes.c_uint32,
                                    ctypes.c_char_p, ctypes.c_uint32, u32p, u32p, u32p]

CODE_BASE = 0x100000
STATE_BASE = 0x200000
HELPER_BASE = 0x300000
SENTINEL = 0x120000
STATE_SIZE = 128
MEMHELPER_ADDR = HELPER_BASE
SHIFTHELPER_ADDR = HELPER_BASE + 4
SPECIALHELPER_ADDR = HELPER_BASE + 8
CYCLEHELPER_ADDR = HELPER_BASE + 12


def compile_arm(words):
    raw = b"".join(struct.pack("<I", w & 0xFFFFFFFF) for w in words)
    out = ctypes.create_string_buffer(1 << 16)
    size = ctypes.c_uint32()
    consumed = ctypes.c_uint32()
    instrs = ctypes.c_uint32()
    rc = codegen.aot_compile_arm(raw, len(raw), 0x1000, out, 1 << 16,
                                 ctypes.byref(size), ctypes.byref(consumed), ctypes.byref(instrs))
    return {
        "ok": rc == 1,
        "host": bytes(out.raw[:size.value]) if rc == 1 else b"",
        "bytes": consumed.value,
        "instrs": instrs.value,
    }


class A64Runner:
    """Minimal AArch64 runner: helper slots are RET stubs (we only check guest
    register state, not cycle accounting, which Phase 7 tests cover)."""

    def __init__(self):
        self.mu = Uc(UC_ARCH_ARM64, UC_MODE_ARM)
        self.mu.mem_map(CODE_BASE, 0x10000)
        self.mu.mem_map(STATE_BASE, 0x1000)
        self.mu.mem_map(HELPER_BASE, 0x1000)
        self.mu.mem_map(SENTINEL, 0x1000)
        self.mu.mem_write(SENTINEL, struct.pack("<I", 0xD65F03C0))
        self.mu.mem_write(HELPER_BASE, struct.pack("<IIII", 0xD65F03C0, 0xD65F03C0,
                                                   0xD65F03C0, 0xD65F03C0))
        self.mu.hook_add(UC_HOOK_CODE, self._on_sentinel, begin=SENTINEL, end=SENTINEL)
        self.run_count = 0

    def _on_sentinel(self, uc, address, size, user_data):
        uc.emu_stop()

    def run(self, host, regs, cpsr):
        mu = self.mu
        mu.mem_write(CODE_BASE, host)
        try:
            mu.ctl_remove_cache(CODE_BASE, CODE_BASE + 0x1000)
        except Exception:
            pass
        st = struct.pack("<16I4I5Q2I", *[(r & 0xFFFFFFFF) for r in regs], cpsr & 0xFFFFFFFF,
                         0, 0, 0, 0, MEMHELPER_ADDR, SHIFTHELPER_ADDR, SPECIALHELPER_ADDR,
                         CYCLEHELPER_ADDR, 0, 0)
        mu.mem_write(STATE_BASE, st)
        mu.reg_write(UC_ARM64_REG_X0, STATE_BASE)
        mu.reg_write(UC_ARM64_REG_X30, SENTINEL)
        mu.reg_write(UC_ARM64_REG_SP, STATE_BASE + 0x800)
        mu.emu_start(CODE_BASE, 0)
        self.run_count += 1
        raw = mu.mem_read(STATE_BASE, STATE_SIZE)
        vals = struct.unpack("<16I4I5Q2I", raw)
        return {"regs": list(vals[:16]), "cpsr": vals[16], "instrcount": vals[19]}


def test_supported_block_runs_and_counts_executed():
    lib.aot_stats_reset()
    # MOV R0,#1 ; ADD R0,R0,#2  -> R0 = 3
    blk = compile_arm([0xE3A00001, 0xE2800002])
    assert blk["ok"], "MOV/ADD should compile"
    assert blk["instrs"] == 2 and blk["bytes"] == 8
    regs = [0] * 16
    regs[15] = 0x1000 + 4
    out = runner.run(blk["host"], regs, 0)
    assert out["regs"][0] == 3, hex(out["regs"][0])
    assert out["instrcount"] == 2
    # TryRunStaticBlock records Executed only after SyncFromState (the block ran).
    lib.aot_stats_record_outcome(OUT_EXECUTED)
    lib.aot_stats_record_compilation()
    assert lib.aot_stats_executions() == 1
    assert lib.aot_stats_compilations() == 1
    assert lib.aot_stats_attempts() == 1
    assert lib.aot_stats_counter_execution_percent() == 100.0
    assert lib.aot_stats_counter_fallback_percent() == 0.0


def test_unsupported_block_rejected_and_counts_unsupported():
    lib.aot_stats_reset()
    # CDP (0xEE000000) is outside the supported subset -> whole block rejected.
    blk = compile_arm([0xEE000000])
    assert not blk["ok"] and blk["bytes"] == 0 and blk["instrs"] == 0
    # Runtime caches a miss and records Unsupported, then returns false so the
    # caller runs the JIT for the block.
    lib.aot_stats_record_outcome(OUT_UNSUPPORTED)
    assert lib.aot_stats_unsupported() == 1
    assert lib.aot_stats_executions() == 0
    assert lib.aot_stats_attempts() == 1
    assert lib.aot_stats_counter_unsupported_percent() == 100.0
    assert lib.aot_stats_counter_fallback_percent() == 0.0


def test_mixed_ledger_matches_phase_report_model():
    lib.aot_stats_reset()
    lib.aot_stats_record_outcome(OUT_EXECUTED)
    lib.aot_stats_record_compilation()
    lib.aot_stats_record_outcome(OUT_EXECUTED)       # cached block re-run
    lib.aot_stats_record_outcome(OUT_UNSUPPORTED)    # cached miss
    lib.aot_stats_record_outcome(OUT_FALLBACK)       # non-executable region
    assert lib.aot_stats_executions() == 2
    assert lib.aot_stats_compilations() == 1
    assert lib.aot_stats_attempts() == 4
    assert abs(lib.aot_stats_counter_execution_percent() - 50.0) < 1e-9
    assert abs(lib.aot_stats_counter_unsupported_percent() - 25.0) < 1e-9
    assert abs(lib.aot_stats_counter_fallback_percent() - 25.0) < 1e-9


def _read(rel):
    return (ROOT / rel).read_text(encoding="utf-8", errors="replace")


def test_source_default_off_and_jit_fallback_wiring():
    runtime = _read("android/app/src/main/cpp/StaticAot/StaticAotRuntime.cpp")
    assert "std::atomic<bool> gEnabled{false};" in runtime, "static core must default off"
    wrapper = runtime[runtime.index("bool TryRunStaticBlock("):]
    assert "if (!gEnabled.load(std::memory_order_acquire)) return false;" in wrapper
    # Disabled dispatches return before any outcome is recorded.
    assert wrapper.index("if (!gEnabled.load") < wrapper.index("RecordOutcome")

    internal = runtime[runtime.index("RunStaticBlockInternal("):runtime.index("bool TryRunStaticBlock(")]
    assert "outcome = StaticRunOutcome::Executed;" in internal
    assert "outcome = StaticRunOutcome::Unsupported;" in internal
    assert "return false;" in internal

    jni = _read("android/app/src/main/cpp/FlipNativeJNI.cpp")
    for sym in ("nativeGetStaticAotStats", "nativeResetStaticAotStats",
                "nativeIsStaticAotEnabled", "StaticGetStats"):
        assert sym in jni, f"JNI missing {sym}"

    bridge = _read("android/app/src/main/java/com/flipnative/app/engine/FlipNativeBridge.kt")
    for sym in ("nativeGetStaticAotStats", "nativeResetStaticAotStats",
                "nativeIsStaticAotEnabled"):
        assert sym in bridge, f"Kotlin bridge missing {sym}"

    stats_kt = _read("android/app/src/main/java/com/flipnative/app/data/StaticCoreDiagnostics.kt")
    assert "EXPERIMENTAL" in stats_kt
    logs = _read("android/app/src/main/java/com/flipnative/app/data/LogManager.kt")
    assert "StaticCoreDiagnostics.buildReportSection()" in logs

    repo = _read("android/app/src/main/java/com/flipnative/app/data/SettingsRepository.kt")
    assert 'staticCoreExperimental = prefs.getBoolean("static_core_experimental", false)' in repo
    models = _read("android/app/src/main/java/com/flipnative/app/model/GameModels.kt")
    assert "val staticCoreExperimental: Boolean = false" in models

    patch = _read("android/app/src/main/cpp/patches/melonDS-flipnative.patch")
    assert "IsStaticAotEnabled() &&" in patch, "patched core must gate static core on the toggle"
    assert "TryRunStaticBlock(this, instrAddr, (CPSR & 0x20) != 0)" in patch
    assert "LookUpBlock" in patch, "JIT path must remain in the patched core"


runner = A64Runner()

TESTS = [v for k, v in sorted(globals().items()) if k.startswith("test_") and callable(v)]


def main():
    failed = 0
    for fn in TESTS:
        try:
            fn()
            print(f"PASS {fn.__name__}")
        except Exception as exc:  # noqa: BLE001
            failed += 1
            print(f"FAIL {fn.__name__}: {type(exc).__name__}: {exc}")
    print("-" * 60)
    print(f"Tests: {len(TESTS) - failed} passed, {failed} failed; "
          f"AArch64 block runs: {runner.run_count}")
    if failed:
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
