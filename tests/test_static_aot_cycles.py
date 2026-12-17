#!/usr/bin/env python3
"""Phase 7 Unicorn tests: per-instruction cycle accounting, IRQ/Halt checkpoints
and data-abort handoff for the static AOT core.

The generated AArch64 blocks run on Unicorn with a Python model of the four
StaticCpuState runtime trampolines. The model mirrors the C++ trampolines in
StaticAotRuntime.cpp, which in turn call melonDS's AddCycles_C / AddCycles_CI /
AddCycles_CDI / AddCycles_CD and JumpTo paths (ARMv5 region timing rules and
ARMv4 ARM7MemTimings tables). The C++ trampoline itself is compiled for Android
in the NDK build; these host tests verify the emitted code's call sequence,
arguments, state handoff and early-exit behavior.
"""
import ctypes
import os
import struct
import subprocess
import sys
from pathlib import Path

from unicorn import Uc, UcError, UC_ARCH_ARM64, UC_MODE_ARM, UC_HOOK_CODE
from unicorn.arm64_const import (UC_ARM64_REG_PC, UC_ARM64_REG_SP, UC_ARM64_REG_X0,
                                 UC_ARM64_REG_X1, UC_ARM64_REG_X2, UC_ARM64_REG_X3,
                                 UC_ARM64_REG_X4, UC_ARM64_REG_X30)

ROOT = Path(__file__).resolve().parents[1]
CPP = ROOT / "android/app/src/main/cpp"
DLL = Path(os.environ.get("TMPDIR", "E:/Hermes/profiles/coder/cache/scratch")) / "flip_static_aot_cycles_test.dll"

subprocess.run([
    "g++", "-std=c++17", "-shared", "-static", "-O2", "-I", str(CPP),
    str(ROOT / "tests/static_aot_bridge.cpp"),
    str(CPP / "StaticAot/ArmDecode.cpp"),
    str(CPP / "StaticAot/AArch64Emitter.cpp"),
    str(CPP / "StaticAot/StaticAotCodegen.cpp"),
    "-o", str(DLL),
], check=True)
lib = ctypes.CDLL(str(DLL))
lib.aot_compile_cpu.restype = ctypes.c_int
lib.aot_compile_cpu.argtypes = [ctypes.c_char_p, ctypes.c_uint32, ctypes.c_uint32, ctypes.c_int,
                                ctypes.c_uint32, ctypes.c_char_p, ctypes.c_uint32,
                                ctypes.POINTER(ctypes.c_uint32), ctypes.POINTER(ctypes.c_uint32),
                                ctypes.POINTER(ctypes.c_uint32), ctypes.POINTER(ctypes.c_uint32)]
lib.aot_shift_operand.restype = ctypes.c_uint32
lib.aot_shift_operand.argtypes = [ctypes.c_uint32, ctypes.c_uint32, ctypes.c_uint32,
                                  ctypes.c_uint32, ctypes.POINTER(ctypes.c_uint32)]
lib.aot_arm7_mul_internal.restype = ctypes.c_int32
lib.aot_arm7_mul_internal.argtypes = [ctypes.c_uint32, ctypes.c_uint32]
lib.aot_arm9_code_fetch.restype = ctypes.c_int32
lib.aot_arm9_code_fetch.argtypes = [ctypes.c_int32, ctypes.c_uint32, ctypes.c_uint32, ctypes.c_int]
lib.aot_arm9_data_cycles.restype = ctypes.c_int32
lib.aot_arm9_data_cycles.argtypes = [ctypes.c_int32, ctypes.c_int32]
lib.aot_arm7_data_cycles.restype = ctypes.c_int32
lib.aot_arm7_data_cycles.argtypes = [ctypes.c_int32, ctypes.c_int32, ctypes.c_uint32,
                                     ctypes.c_uint32, ctypes.c_int]

CODE, STATE, HELPER, STOP = 0x100000, 0x200000, 0x300000, 0x400000
STATE_BYTES = 128
MEMHELPER_ADDR = HELPER
SHIFTHELPER_ADDR = HELPER + 4
SPECIALHELPER_ADDR = HELPER + 8
CYCLEHELPER_ADDR = HELPER + 12

# Helper ABI constants (lock-step with StaticAotRuntime.h).
READ8, READ16, READ32, READ32S = 0, 1, 2, 3
WRITE8, WRITE16, WRITE32, WRITE32S = 4, 5, 6, 7
CYC_CODE, CYC_INTERNAL, CYC_DATALOAD, CYC_DATASTORE, CYC_ARM7MUL, CYC_DATALOAD_POSTJUMP = 0, 1, 2, 3, 4, 5
MUL_MUL, MUL_MLA, MUL_LONGU, MUL_LONGS, MUL_THUMB = 0, 1, 2, 3, 4
SPEC_SVC, SPEC_MRS, SPEC_MSR, SPEC_MRC, SPEC_MCR, SPEC_JUMP = 0, 1, 2, 3, 4, 5

ST_EXIT, ST_ABORT, ST_HALTED, ST_IRQ, ST_IDLE = 1, 2, 4, 8, 16
EXC_BASE = 0xFFFF0000


def encode(words, thumb=False):
    fmt = "<" + ("H" if thumb else "I") * len(words)
    return struct.pack(fmt, *[w & (0xFFFF if thumb else 0xFFFFFFFF) for w in words])


def compile_block(words, thumb=False, addr=0x1000, cpu=0):
    guest = encode(words, thumb)
    out = ctypes.create_string_buffer(1 << 16)
    size = ctypes.c_uint32(); consumed = ctypes.c_uint32()
    instrs = ctypes.c_uint32(); memops = ctypes.c_uint32()
    ok = lib.aot_compile_cpu(guest, len(guest), addr, int(thumb), cpu, out, len(out),
                             ctypes.byref(size), ctypes.byref(consumed),
                             ctypes.byref(instrs), ctypes.byref(memops))
    return {"ok": ok == 1, "bytes": consumed.value, "instrs": instrs.value,
            "memops": memops.value, "host": bytes(out.raw[:size.value]) if ok == 1 else b""}


def arm7_mul_internal(kind, v):
    # Calls the real C++ Arm7MulInternalCycles helper (StaticAotTiming.h).
    return lib.aot_arm7_mul_internal(kind, v & 0xFFFFFFFF)


class Harness:
    def __init__(self):
        self.uc = Uc(UC_ARCH_ARM64, UC_MODE_ARM)
        for base in (CODE, STATE, HELPER, STOP):
            self.uc.mem_map(base, 0x10000 if base == CODE else 0x1000)
        self.uc.mem_write(HELPER, struct.pack("<IIII", 0xD65F03C0, 0xD65F03C0,
                                              0xD65F03C0, 0xD65F03C0))
        self.uc.mem_write(STOP, struct.pack("<I", 0xD65F03C0))
        self.uc.hook_add(UC_HOOK_CODE, self._on_mem, begin=MEMHELPER_ADDR, end=MEMHELPER_ADDR)
        self.uc.hook_add(UC_HOOK_CODE, self._on_shift, begin=SHIFTHELPER_ADDR, end=SHIFTHELPER_ADDR)
        self.uc.hook_add(UC_HOOK_CODE, self._on_special, begin=SPECIALHELPER_ADDR, end=SPECIALHELPER_ADDR)
        self.uc.hook_add(UC_HOOK_CODE, self._on_cycle, begin=CYCLEHELPER_ADDR, end=CYCLEHELPER_ADDR)
        self.uc.hook_add(UC_HOOK_CODE, lambda u, a, s, d: u.emu_stop(), begin=STOP, end=STOP)
        self.memory = {}
        self.reset_config()

    def reset_config(self):
        self.cpu = 0
        self.region_cc9 = 3          # ARM9 RegionCodeCycles (0xFF = cached hax)
        self.itcm_size9 = 0
        # ARM9 data timings per region byte: (8/16-bit, 32-bit, sequential add)
        self.mt9 = {0x02: (3, 5, 2)}
        self.mt9_default = (2, 4, 2)
        # ARM7MemTimings rows per region byte: [N16, S16, N32, S32]
        self.mt7 = {0x00: [2, 3, 5, 4], 0x02: [3, 4, 7, 6], 0x03: [2, 2, 4, 4]}
        self.mt7_default = [2, 3, 5, 4]
        self.halted = 0
        self.idle_loop = 0
        self.irq_pending = False
        self.halt_on_write = None
        self.irq_on_write = None
        self.abort_read_addr = None
        self.abort_write_addr = None
        self.calls = []            # memory helper calls (op, addr, value, instr_addr)
        self.cycle_calls = []      # (op, arg1, arg2, instr_addr)
        self.special_calls = []    # (op, arg, pc_addr)
        self.abort_occurred = False

    def clear_events(self):
        self.memory.clear()
        self.reset_config()

    # ---- model timing helpers ------------------------------------------------
    def mt9_row(self, addr):
        return self.mt9.get((addr >> 24) & 0xFF, self.mt9_default)

    def mt7_row_for_index(self, idx):
        region = (idx >> 9) & 0xFF
        return self.mt7.get(region, self.mt7_default)

    def mt7_row_for_addr(self, addr):
        return self.mt7.get((addr >> 24) & 0xFF, self.mt7_default)

    def status_now(self, cpsr):
        s = 0
        if self.halted:
            s |= ST_HALTED | ST_EXIT
        if self.idle_loop:
            s |= ST_IDLE | ST_EXIT
        if self.irq_pending and not (cpsr & 0x80):
            s |= ST_IRQ | ST_EXIT
        return s

    # ---- state I/O -----------------------------------------------------------
    def _read_state(self):
        raw = self.uc.mem_read(STATE, STATE_BYTES)
        vals = struct.unpack("<16I4I5Q2I", raw)
        return (list(vals[:16]), vals[16], vals[17], vals[18], vals[19],
                vals[25], vals[26])

    def _write_state(self, regs=None, cpsr=None, status=None):
        raw = bytearray(self.uc.mem_read(STATE, STATE_BYTES))
        if regs is not None:
            struct.pack_into("<16I", raw, 0, *[r & 0xFFFFFFFF for r in regs])
        if cpsr is not None:
            struct.pack_into("<I", raw, 64, cpsr & 0xFFFFFFFF)
        if status is not None:
            struct.pack_into("<I", raw, 120, status & 0xFFFFFFFF)
        self.uc.mem_write(STATE, bytes(raw))

    def _add_cycles(self, delta):
        raw = bytearray(self.uc.mem_read(STATE, STATE_BYTES))
        cycles = struct.unpack_from("<i", raw, 68)[0]
        struct.pack_into("<i", raw, 68, cycles + delta)
        self.uc.mem_write(STATE, bytes(raw))

    def _return(self, value):
        self.uc.reg_write(UC_ARM64_REG_X0, value & 0xFFFFFFFF)
        self.uc.reg_write(UC_ARM64_REG_PC, self.uc.reg_read(UC_ARM64_REG_X30))

    # ---- JumpTo model --------------------------------------------------------
    def _code_read_cycles9(self, addr, branch):
        """CodeRead32's CodeCycles update for ARM9 (CP15.cpp)."""
        if addr < self.itcm_size9:
            return 1
        cc = self.region_cc9
        if cc == 0xFF:
            return 3 if (branch or (addr & 0x1F) == 0) else 1
        return cc

    def _do_jump(self, regs, cpsr, target, pc_addr):
        thumb = bool(cpsr & 0x20)
        # The helper sets cpu->R[15] = pipeline PC before JumpTo.
        regs[15] = (pc_addr + (4 if thumb else 8)) & 0xFFFFFFFF
        if self.cpu == 0:
            if target & 1:
                addr = target & ~1
                regs[15] = (addr + 2) & 0xFFFFFFFF
                cpsr |= 0x20
                if addr & 2:
                    c1 = self._code_read_cycles9(addr - 2, True)
                    self.cpu_cc9_last = c1
                    self._add_cycles(c1)
                    c2 = self._code_read_cycles9(addr + 2, False)
                    self.cpu_cc9_last = c2
                    self._add_cycles(c2)
                else:
                    c = self._code_read_cycles9(addr, True)
                    self.cpu_cc9_last = c
                    self._add_cycles(c)
            else:
                addr = target & ~3
                regs[15] = (addr + 4) & 0xFFFFFFFF
                cpsr &= ~0x20 & 0xFFFFFFFF
                c1 = self._code_read_cycles9(addr, True)
                self._add_cycles(c1)
                c2 = self._code_read_cycles9(addr + 4, False)
                self.cpu_cc9_last = c2
                self._add_cycles(c2)
            self.cpu_r15 = regs[15]
            self.cpu_thumb = bool(cpsr & 0x20)
        else:
            code_region = (target >> 24) & 0xFF
            code_idx = (target >> 15) & 0x1FFFF
            row = self.mt7_row_for_index(code_idx)
            self.cpu_region7 = code_region
            self.cpu_code_idx7 = code_idx
            if target & 1:
                addr = target & ~1
                regs[15] = (addr + 2) & 0xFFFFFFFF
                cpsr |= 0x20
                self._add_cycles(row[0] + row[1])
            else:
                addr = target & ~3
                regs[15] = (addr + 4) & 0xFFFFFFFF
                cpsr &= ~0x20 & 0xFFFFFFFF
                self._add_cycles(row[2] + row[3])
            self.cpu_r15 = regs[15]
            self.cpu_thumb = bool(cpsr & 0x20)
        return regs, cpsr

    # ---- memory helper model -------------------------------------------------
    def _on_mem(self, uc, address, size, _):
        op = uc.reg_read(UC_ARM64_REG_X1) & 0xFFFFFFFF
        addr = uc.reg_read(UC_ARM64_REG_X2) & 0xFFFFFFFF
        value = uc.reg_read(UC_ARM64_REG_X3) & 0xFFFFFFFF
        instr_addr = uc.reg_read(UC_ARM64_REG_X4) & 0xFFFFFFFF
        self.calls.append((op, addr, value, instr_addr))
        regs, cpsr, cycles, codecycles, instr_count, status, datacycles = self._read_state()
        thumb = bool(cpsr & 0x20)
        pipeline = (instr_addr + (4 if thumb else 8)) & 0xFFFFFFFF
        is_read = op in (READ8, READ16, READ32, READ32S)
        is_write = op in (WRITE8, WRITE16, WRITE32, WRITE32S)

        abort = False
        if is_read and self.abort_read_addr is not None and (addr & ~3) == (self.abort_read_addr & ~3):
            abort = True
        if is_write and self.abort_write_addr is not None and (addr & ~3) == (self.abort_write_addr & ~3):
            abort = True

        result = 0
        if not abort:
            width = {READ8: 1, READ16: 2, READ32: 4, READ32S: 4,
                     WRITE8: 1, WRITE16: 2, WRITE32: 4, WRITE32S: 4}[op]
            if is_read:
                aligned = addr & ~(width - 1)
                result = sum(self.memory.get((aligned + i) & 0xFFFFFFFF, 0) << (8 * i)
                             for i in range(width))
                if width == 4 and (addr & 3):
                    sh = (addr & 3) * 8
                    result = ((result >> sh) | (result << (32 - sh))) & 0xFFFFFFFF
            else:
                aligned = addr & ~(width - 1)
                for i in range(width):
                    self.memory[(aligned + i) & 0xFFFFFFFF] = (value >> (8 * i)) & 0xFF
                if self.halt_on_write is not None and (addr & ~3) == (self.halt_on_write & ~3):
                    self.halted = 1
                if self.irq_on_write is not None and (addr & ~3) == (self.irq_on_write & ~3):
                    self.irq_pending = True

            # DataCycles / DataRegion updates (ARMv5 CP15.cpp / ARMv4 ARM.cpp).
            if self.cpu == 0:
                row = self.mt9_row(addr)
                if op in (READ32, WRITE32):
                    self.data_cycles = row[1]
                elif op in (READ32S, WRITE32S):
                    self.data_cycles += row[2]
                else:
                    self.data_cycles = row[0]
                self.data_region = addr
            else:
                row = self.mt7_row_for_addr(addr)
                masked = addr & (~3 if op in (READ32, WRITE32, READ32S, WRITE32S) else
                                 (~1 if op in (READ16, WRITE16) else 0xFFFFFFFF))
                self.data_region = masked
                if op in (READ32, WRITE32):
                    self.data_cycles = row[2]
                elif op in (READ32S, WRITE32S):
                    self.data_cycles += row[3]
                else:
                    self.data_cycles = row[0]
            status = self.status_now(cpsr)
            self._write_state(status=status)
            raw = bytearray(self.uc.mem_read(STATE, STATE_BYTES))
            struct.pack_into("<I", raw, 124, self.data_cycles & 0xFFFFFFFF)
            self.uc.mem_write(STATE, bytes(raw))
            self._return(result)
            return

        # Data abort (ARMv5 DataAbort -> JumpTo(ExceptionBase + 0x10)).
        self.abort_occurred = True
        oldcpsr = cpsr
        cpsr = ((cpsr & ~0xBF) | 0x97) & 0xFFFFFFFF
        regs[14] = (pipeline + (4 if thumb else 0)) & 0xFFFFFFFF
        regs, cpsr = self._do_jump(regs, cpsr, EXC_BASE + 0x10, instr_addr)
        # JumpTo()'s own cycle addition happened in _do_jump via state cycles.
        status = self.status_now(cpsr) | ST_ABORT | ST_EXIT
        self._write_state(regs=regs, cpsr=cpsr, status=status)
        self._return(0)

    # ---- shift helper model --------------------------------------------------
    def _on_shift(self, uc, address, size, _):
        op = uc.reg_read(UC_ARM64_REG_X1) & 0xFFFFFFFF
        value = uc.reg_read(UC_ARM64_REG_X2) & 0xFFFFFFFF
        amount = uc.reg_read(UC_ARM64_REG_X3) & 0xFFFFFFFF
        raw = self.uc.mem_read(STATE, STATE_BYTES)
        cpsr = struct.unpack_from("<I", raw, 64)[0]
        out = ctypes.c_uint32()
        result = lib.aot_shift_operand(cpsr, op, value, amount, ctypes.byref(out))
        raw = bytearray(self.uc.mem_read(STATE, STATE_BYTES))
        struct.pack_into("<I", raw, 64, out.value)
        self.uc.mem_write(STATE, bytes(raw))
        self._return(result)

    # ---- special helper model ------------------------------------------------
    def _on_special(self, uc, address, size, _):
        op = uc.reg_read(UC_ARM64_REG_X1) & 0xFFFFFFFF
        arg = uc.reg_read(UC_ARM64_REG_X2) & 0xFFFFFFFF
        pc_addr = uc.reg_read(UC_ARM64_REG_X3) & 0xFFFFFFFF
        self.special_calls.append((op, arg, pc_addr))
        regs, cpsr, *_ = self._read_state()
        thumb = bool(cpsr & 0x20)
        pipeline = (pc_addr + (4 if thumb else 8)) & 0xFFFFFFFF
        took = 0
        if op == SPEC_JUMP:
            regs, cpsr = self._do_jump(regs, cpsr, arg, pc_addr)
        elif op == SPEC_SVC:
            old = cpsr
            cpsr = ((cpsr & ~0xBF) | 0x93) & 0xFFFFFFFF
            regs[14] = (pipeline - (2 if thumb else 4)) & 0xFFFFFFFF
            regs, cpsr = self._do_jump(regs, cpsr, EXC_BASE + 0x08, pc_addr)
            took = 1
        elif op == SPEC_MRS:
            regs[(arg >> 12) & 0xF] = cpsr
        elif op == SPEC_MSR:
            old = cpsr
            mask = 0
            if arg & (1 << 16): mask |= 0x000000FF
            if arg & (1 << 17): mask |= 0x0000FF00
            if arg & (1 << 18): mask |= 0x00FF0000
            if arg & (1 << 19): mask |= 0xFF000000
            if not (arg & (1 << 22)): mask &= 0xFFFFFFDF
            if (cpsr & 0x1F) == 0x10: mask &= 0xFFFFFF00
            if arg & (1 << 25):
                imm8 = arg & 0xFF
                rot = (arg >> 7) & 0x1E
                val = ((imm8 >> rot) | (imm8 << (32 - rot))) & 0xFFFFFFFF if rot else imm8
            else:
                val = regs[arg & 0xF]
            val |= 0x10
            cpsr = ((cpsr & ~mask) | (val & mask)) & 0xFFFFFFFF
            # model: T bit cannot change via MSR CPSR
            cpsr = (cpsr & ~0x20) | (old & 0x20)
        elif op in (SPEC_MRC, SPEC_MCR):
            if (cpsr & 0x1F) == 0x10:
                cpsr = ((cpsr & ~0xBF) | 0x9B) & 0xFFFFFFFF
                regs[14] = (pipeline - (2 if thumb else 4)) & 0xFFFFFFFF
                regs, cpsr = self._do_jump(regs, cpsr, EXC_BASE + 0x04, pc_addr)
                took = 1
            else:
                cp = (arg >> 8) & 0xF
                rt = (arg >> 12) & 0xF
                if self.cpu == 0 and cp == 15:
                    if op == SPEC_MRC:
                        regs[rt] = 0xC0DE0000
                elif self.cpu == 1 and cp == 14:
                    pass
                else:
                    cpsr = ((cpsr & ~0xBF) | 0x9B) & 0xFFFFFFFF
                    regs[14] = (pipeline - (2 if thumb else 4)) & 0xFFFFFFFF
                    regs, cpsr = self._do_jump(regs, cpsr, EXC_BASE + 0x04, pc_addr)
                    took = 1
        self._write_state(regs=regs, cpsr=cpsr, status=self.status_now(cpsr))
        self._return(took)

    # ---- cycle helper model --------------------------------------------------
    def _on_cycle(self, uc, address, size, _):
        op = uc.reg_read(UC_ARM64_REG_X1) & 0xFFFFFFFF
        a1 = uc.reg_read(UC_ARM64_REG_X2) & 0xFFFFFFFF
        a2 = uc.reg_read(UC_ARM64_REG_X3) & 0xFFFFFFFF
        instr_addr = uc.reg_read(UC_ARM64_REG_X4) & 0xFFFFFFFF
        self.cycle_calls.append((op, a1, a2, instr_addr))
        raw = self.uc.mem_read(STATE, STATE_BYTES)
        cpsr = struct.unpack_from("<I", raw, 64)[0]
        thumb = bool(cpsr & 0x20)

        if op == CYC_DATALOAD_POSTJUMP:
            if self.cpu == 0:
                numC = 0 if (self.cpu_r15 & 2) else self.cpu_cc9_last
                add = lib.aot_arm9_data_cycles(numC, self.data_cycles)
            else:
                row = self.mt7_row_for_index(self.cpu_code_idx7)
                numC = row[0 if self.cpu_thumb else 2]
                add = lib.aot_arm7_data_cycles(numC, self.data_cycles, self.cpu_region7,
                                               (self.data_region >> 24) & 0xFF, 1)
            self._add_cycles(add)
            self._return(0)
            return

        if self.cpu == 0:
            cc = lib.aot_arm9_code_fetch(self.region_cc9, self.itcm_size9,
                                         instr_addr, int(thumb))
            self.cpu_codecycles9 = cc
            if op == CYC_CODE:
                add = cc
            elif op == CYC_INTERNAL:
                add = cc + a1
            elif op in (CYC_DATALOAD, CYC_DATASTORE):
                add = lib.aot_arm9_data_cycles(cc, self.data_cycles)
            elif op == CYC_DATALOAD_POSTJUMP:
                add = 0
            else:
                add = cc
            code_side = cc
        else:
            row = self.mt7_row_for_index(self.cpu_code_idx7)
            seq = (op == CYC_CODE)
            code_side = row[1 if thumb else 3] if seq else row[0 if thumb else 2]
            if op == CYC_CODE:
                add = code_side
            elif op == CYC_INTERNAL:
                add = code_side + a1
            elif op == CYC_DATALOAD:
                add = lib.aot_arm7_data_cycles(code_side, self.data_cycles, self.cpu_region7,
                                               (self.data_region >> 24) & 0xFF, 1)
            elif op == CYC_DATASTORE:
                add = lib.aot_arm7_data_cycles(code_side, self.data_cycles, self.cpu_region7,
                                               (self.data_region >> 24) & 0xFF, 0)
            elif op == CYC_ARM7MUL:
                add = code_side + arm7_mul_internal(a1, a2)
            else:
                add = 0
        raw = bytearray(self.uc.mem_read(STATE, STATE_BYTES))
        cycles = struct.unpack_from("<i", raw, 68)[0]
        struct.pack_into("<i", raw, 68, cycles + add)
        struct.pack_into("<I", raw, 72, code_side & 0xFFFFFFFF)
        self.uc.mem_write(STATE, bytes(raw))
        self._return(0)

    # ---- block execution -----------------------------------------------------
    def run(self, host, regs, cpsr, addr=0x1000, cpu=0, instr_count=0):
        self.cpu = cpu
        self.calls.clear()
        self.cycle_calls.clear()
        self.special_calls.clear()
        self.abort_occurred = False
        self.data_cycles = 0
        self.data_region = 0
        self.cpu_cc9_last = self.region_cc9 if self.region_cc9 != 0xFF else 3
        self.cpu_code_idx7 = (addr >> 15) & 0x1FFFF
        self.cpu_region7 = (addr >> 24) & 0xFF
        self.cpu_r15 = (addr + (2 if (cpsr & 0x20) else 4)) & 0xFFFFFFFF
        self.cpu_thumb = bool(cpsr & 0x20)
        self.uc.mem_write(CODE, host)
        try:
            self.uc.ctl_remove_cache(CODE, CODE + 0x10000)
        except Exception:
            pass
        regs = [r & 0xFFFFFFFF for r in regs] + [0] * (16 - len(regs))
        st = struct.pack("<16I4I5Q2I", *regs, cpsr & 0xFFFFFFFF, 0, 0,
                         instr_count & 0xFFFFFFFF, 0, MEMHELPER_ADDR, SHIFTHELPER_ADDR,
                         SPECIALHELPER_ADDR, CYCLEHELPER_ADDR, 0, 0)
        self.uc.mem_write(STATE, st)
        self.uc.reg_write(UC_ARM64_REG_X0, STATE)
        self.uc.reg_write(UC_ARM64_REG_X30, STOP)
        self.uc.reg_write(UC_ARM64_REG_SP, STATE + 0x800)
        self.uc.emu_start(CODE, 0)
        raw = self.uc.mem_read(STATE, STATE_BYTES)
        vals = struct.unpack("<16I4I5Q2I", raw)
        return {
            "regs": list(vals[:16]), "cpsr": vals[16],
            "cycles": struct.unpack_from("<i", raw, 68)[0],
            "codecycles": struct.unpack_from("<i", raw, 72)[0],
            "instrcount": vals[19],
            "status": struct.unpack_from("<I", raw, 120)[0],
            "datacycles": struct.unpack_from("<i", raw, 124)[0],
        }


H = Harness()


def enc_dp(opcode, rd=0, rn=0, rm=0, imm8=0, rot=0, is_imm=False, S=0, cond=0xE):
    w = (cond << 28) | (int(is_imm) << 25) | (opcode << 21) | (S << 20)
    if opcode not in (0xD, 0xF):
        w |= rn << 16
    w |= rd << 12
    if is_imm:
        w |= (rot << 8) | (imm8 & 0xFF)
    else:
        w |= rm
    return w & 0xFFFFFFFF


def enc_dp_shift(opcode, rd, rn, rm, shift_type, amount=0, S=0, cond=0xE, rs=None):
    w = (cond << 28) | (opcode << 21) | (S << 20)
    if opcode not in (0xD, 0xF):
        w |= rn << 16
    w |= rd << 12
    w |= (shift_type << 5) | rm
    if rs is None:
        w |= (amount & 0x1F) << 7
    else:
        w |= rs << 8 | (1 << 4)
    return w & 0xFFFFFFFF


def enc_mul(rd, rm, rs, S=0, cond=0xE):
    return ((cond << 28) | (S << 20) | (rd << 16) | (rs << 8) | 0x90 | rm) & 0xFFFFFFFF


def enc_mla(rd, rm, rs, rn, S=0, cond=0xE):
    return ((cond << 28) | (1 << 21) | (S << 20) | (rd << 16) | (rn << 12) | (rs << 8) |
            0x90 | rm) & 0xFFFFFFFF


def enc_mull(kind, rdhi, rdlo, rm, rs, S=0, cond=0xE):
    return ((cond << 28) | (kind << 21) | (S << 20) | (rdhi << 16) | (rdlo << 12) |
            (rs << 8) | 0x90 | rm) & 0xFFFFFFFF


def enc_branch(offset, link=False, cond=0xE):
    return ((cond << 28) | ((0xB if link else 0xA) << 24) | ((offset >> 2) & 0xFFFFFF)) & 0xFFFFFFFF


def enc_bx(rm, link=False, cond=0xE):
    return ((cond << 28) | 0x012FFF10 | (0x20 if link else 0) | rm) & 0xFFFFFFFF


def enc_swi(imm24, cond=0xE):
    return ((cond << 28) | 0x0F000000 | (imm24 & 0xFFFFFF)) & 0xFFFFFFFF


def enc_cp(op, cp, cn, cm, rt, opc1=0, opc2=0, cond=0xE):
    lbit = 1 if op == "mrc" else 0
    return ((cond << 28) | 0x0E000010 | ((opc1 & 7) << 21) | (lbit << 20) |
            ((cn & 0xF) << 16) | ((rt & 0xF) << 12) | ((cp & 0xF) << 8) |
            ((opc2 & 7) << 5) | (cm & 0xF)) & 0xFFFFFFFF


def enc_ldr(rd, rn, imm12=0, pre=True, wb=False, byte=False, up=True, cond=0xE):
    w = (cond << 28) | 0x04000000 | (1 << 20) | (rd << 12) | (rn << 16)
    if pre: w |= 1 << 24
    if up: w |= 1 << 23
    if wb: w |= 1 << 21
    if byte: w |= 1 << 22
    w |= imm12 & 0xFFF
    return w & 0xFFFFFFFF


def enc_str(rd, rn, imm12=0, pre=True, wb=False, byte=False, up=True, cond=0xE):
    return enc_ldr(rd, rn, imm12, pre, wb, byte, up, cond) & ~(1 << 20) & 0xFFFFFFFF


def t_fmt1(kind, rd, rm, imm5):
    return (kind << 11) | ((imm5 & 0x1F) << 6) | ((rm & 7) << 3) | (rd & 7)


def t_fmt3(op, rd, imm8):
    return 0x2000 | (op << 11) | ((rd & 7) << 8) | (imm8 & 0xFF)


def t_fmt4(alu, rd, rm):
    return 0x4000 | (alu << 6) | ((rm & 7) << 3) | (rd & 7)


def t_bcond(cond, offset):
    return 0xD000 | ((cond & 0xF) << 8) | ((offset >> 1) & 0xFF)


def t_b(offset):
    return 0xE000 | ((offset >> 1) & 0x7FF)


def t_pop(regs, pc=False):
    return 0xBC00 | (0x100 if pc else 0) | (regs & 0xFF)


def t_bx(rm, link=False):
    return 0x4700 | (0x80 if link else 0) | (((rm >> 3) & 1) << 6) | ((rm & 7) << 3)


def t_swi(imm8):
    return 0xDF00 | (imm8 & 0xFF)


def t_bl_pair(delta, bl=True):
    hi = delta >> 12
    rem = delta - (hi << 12)
    hw1 = 0xF000 | (hi & 0x7FF)
    hw2 = (0xF800 if bl else 0xE800) | ((rem >> 1) & 0x7FF)
    return [hw1 & 0xFFFF, hw2 & 0xFFFF]


def t_fmt5(op, rd, rm):
    return 0x4400 | (op << 8) | (((rd >> 3) & 1) << 7) | (((rm >> 3) & 1) << 6) | \
           ((rm & 7) << 3) | (rd & 7)


def base_regs(addr, thumb=False, **kw):
    regs = [0] * 16
    regs[15] = addr + (2 if thumb else 4)
    for k, v in kw.items():
        regs[int(k[1:])] = v & 0xFFFFFFFF
    return regs


def compile_and_run(words, regs, cpsr, thumb=False, addr=0x1000, cpu=0, clear_memory=False):
    blk = compile_block(words, thumb=thumb, addr=addr, cpu=cpu)
    assert blk["ok"], f"block rejected: {words}"
    if clear_memory:
        H.memory.clear()
    return blk, H.run(blk["host"], regs, cpsr, addr=addr, cpu=cpu)


TESTS = []
FAILURES = []


def test(fn):
    TESTS.append(fn)
    return fn


def eq(got, exp, what):
    if got != exp:
        raise AssertionError(f"{what}: got {got:#x} ({got}) expected {exp:#x} ({exp})")


# ---------------------------------------------------------------------------
# ARM9 cycle accounting
# ---------------------------------------------------------------------------

@test
def test_arm9_alu_shift_and_conditional_cycles():
    H.clear_events()
    H.region_cc9 = 3
    addr = 0x1000
    # MOV r0,#1 ; ADD r1,r2,r3,LSL #1  -> two sequential code costs
    words = [enc_dp(0xD, rd=0, imm8=1, is_imm=True),
             enc_dp_shift(0x4, rd=1, rn=2, rm=3, shift_type=0, amount=1)]
    regs = base_regs(addr, r2=10, r3=4)
    _, out = compile_and_run(words, regs, 0x13, addr=addr)
    eq(out["cycles"], 6, "ARM9 two ALU cycles")
    eq(out["codecycles"], 3, "ARM9 CodeCycles diagnostic")
    eq(out["instrcount"], 2, "InstrCount")
    eq([c[0] for c in H.cycle_calls], [CYC_CODE, CYC_CODE], "ALU cycle ops")

    # Register-shifted operand adds +1 internal cycle (true path).
    word = enc_dp_shift(0x4, rd=1, rn=2, rm=3, shift_type=0, rs=4)
    regs = base_regs(addr, r2=10, r3=4, r4=1)
    _, out = compile_and_run([word], regs, 0x13, addr=addr)
    eq(out["cycles"], 4, "ARM9 reg-shift ALU cycles (3+1)")
    eq([(c[0], c[1]) for c in H.cycle_calls], [(CYC_INTERNAL, 1)], "reg-shift uses CI(1)")

    # Predicated-off register-shift instruction costs AddCycles_C only.
    word = enc_dp_shift(0x4, rd=1, rn=2, rm=3, shift_type=0, cond=0x0, rs=4)
    _, out = compile_and_run([word], regs, 0x13, addr=addr)  # Z=0 -> skipped
    eq(out["cycles"], 3, "predicated-off reg-shift cycles")
    eq([(c[0], c[1]) for c in H.cycle_calls], [(CYC_CODE, 0)], "predicated-off uses Code")
    # Same instruction when taken (Z=1).
    _, out = compile_and_run([word], regs, 0x40000013, addr=addr)
    eq(out["cycles"], 4, "predicated-on reg-shift cycles")
    eq([(c[0], c[1]) for c in H.cycle_calls], [(CYC_INTERNAL, 1)], "predicated-on uses CI(1)")

    # Thumb code fetch costs: aligned halfword 3, second halfword 0, aligned 3.
    taddr = 0x1000
    tw = [t_fmt3(0, 0, 1), t_fmt3(0, 1, 2), t_fmt3(0, 2, 3)]
    regs = base_regs(taddr, thumb=True)
    _, out = compile_and_run(tw, regs, 0x20 | 0x13, thumb=True, addr=taddr)
    eq(out["cycles"], 6, "Thumb 3 instr cycles (3+0+3)")
    eq(out["instrcount"], 3, "Thumb InstrCount")

    # ARM9 cached-memory hax: RegionCodeCycles == 0xFF -> 3 at 32-byte aligned
    # fetch address, 1 otherwise (prefetch branch=false).
    H.region_cc9 = 0xFF
    # Thumb instr at 0x101C (aligned 4) fetches at 0x1020 (0x20 aligned) -> 3.
    _, out = compile_and_run([t_fmt3(0, 0, 1)], base_regs(0x101C, thumb=True),
                             0x20 | 0x13, thumb=True, addr=0x101C)
    eq(out["cycles"], 3, "cached aligned fetch cost")
    # ARM instr at 0x1000 fetches at 0x1008 (not 32-byte aligned) -> 1.
    _, out = compile_and_run([enc_dp(0xD, rd=0, imm8=1, is_imm=True)],
                             base_regs(0x1000), 0x13, addr=0x1000)
    eq(out["cycles"], 1, "cached unaligned fetch cost")

    # ARM9 ITCM: fetch address below ITCMSize costs 1.
    H.region_cc9 = 3
    H.itcm_size9 = 0x2000
    _, out = compile_and_run([enc_dp(0xD, rd=0, imm8=1, is_imm=True)],
                             base_regs(0x1000), 0x13, addr=0x1000)
    eq(out["cycles"], 1, "ITCM fetch cost")
    H.itcm_size9 = 0


@test
def test_arm9_mul_and_pc_write_cycles():
    H.clear_events()
    H.region_cc9 = 3
    addr = 0x1000
    # MUL (S=0) -> CI(1); MULS -> CI(3); MLA -> CI(1); UMULL S=1 -> CI(3).
    cases = [
        (enc_mul(rd=0, rm=1, rs=2, S=0), 3 + 1, CYC_INTERNAL, 1, "MUL"),
        (enc_mul(rd=0, rm=1, rs=2, S=1), 3 + 3, CYC_INTERNAL, 3, "MULS"),
        (enc_mla(rd=0, rm=1, rs=2, rn=3, S=0), 3 + 1, CYC_INTERNAL, 1, "MLA"),
        (enc_mull(4, 1, 0, 2, 3, S=1), 3 + 3, CYC_INTERNAL, 3, "UMULLS"),
    ]
    for word, expected, op, arg, name in cases:
        regs = base_regs(addr, r1=3, r2=5, r3=7)
        _, out = compile_and_run([word], regs, 0x13, addr=addr)
        eq(out["cycles"], expected, f"ARM9 {name} cycles")
        eq([(c[0], c[1]) for c in H.cycle_calls], [(op, arg)], f"ARM9 {name} helper op")

    # MOV PC, LR: AddCycles_C(3) + ARM JumpTo refill (2 fetches * 3 = 6) = 9.
    regs = base_regs(addr, r14=0x2000)
    _, out = compile_and_run([enc_dp(0xD, rd=15, rm=14)], regs, 0x13, addr=addr)
    eq(out["cycles"], 9, "MOV PC,LR cycles (3 + 6 refill)")
    eq([c[0] for c in H.cycle_calls], [CYC_CODE], "MOV PC cycle op")
    eq(out["regs"][15], 0x2004, "MOV PC target R15")
    # MOVEQ PC, LR not taken: AddCycles_C only, R15 = addr + 8.
    word = enc_dp(0xD, rd=15, rm=14, cond=0x0)
    _, out = compile_and_run([word], regs, 0x13, addr=addr)
    eq(out["cycles"], 3, "MOVEQ PC not-taken cycles")
    eq(out["regs"][15], addr + 8, "MOVEQ PC fallthrough")
    # Reg-shift ALU PC write: CI(1) (4) + refill (6) = 10.
    word = enc_dp_shift(0xD, rd=15, rn=0, rm=14, shift_type=0, rs=1)
    regs = base_regs(addr, r14=0x1000, r1=1)
    _, out = compile_and_run([word], regs, 0x13, addr=addr)
    eq(out["cycles"], 4 + 6, "MOV PC shift cycles")
    eq(out["regs"][15], 0x2004, "MOV PC shifted target")


@test
def test_arm9_memory_cycle_accounting():
    H.clear_events()
    H.region_cc9 = 3
    H.mt9 = {0x02: (3, 5, 2)}
    addr = 0x1000
    # LDR: numC=3, numD=5 -> max(3+5-6, max(3,5)) = 5.
    regs = base_regs(addr, r0=0x02000010)
    _, out = compile_and_run([enc_ldr(1, 0)], regs, 0x13, addr=addr)
    eq(out["cycles"], 5, "ARM9 LDR CDI cycles")
    eq(out["datacycles"], 5, "ARM9 DataCycles diagnostic")
    # STR: same ARM9 formula, DataStore op.
    _, out = compile_and_run([enc_str(1, 0)], regs, 0x13, addr=addr)
    eq(out["cycles"], 5, "ARM9 STR CD cycles")
    eq(H.cycle_calls[0][0], CYC_DATASTORE, "STR uses DataStore")
    # LDM two words: DataCycles = 5 then +2 = 7 -> max(3+7-6=4, max(3,7)=7) = 7.
    word = (0xE << 28) | 0x08900006  # LDMIA r0, {r1, r2}
    regs = base_regs(addr, r0=0x02000010)
    _, out = compile_and_run([word], regs, 0x13, addr=addr)
    eq(out["cycles"], 7, "ARM9 LDM cycles")
    eq(out["datacycles"], 7, "ARM9 LDM sequential DataCycles")
    # Predicated-off LDR: AddCycles_C only.
    word = enc_ldr(1, 0) & 0x0FFFFFFF  # cond EQ
    _, out = compile_and_run([word], regs, 0x13, addr=addr)  # Z=0
    eq(out["cycles"], 3, "predicated-off LDR cycles")
    eq(H.cycle_calls[0][0], CYC_CODE, "predicated-off LDR op")


# ---------------------------------------------------------------------------
# ARM7 (ARMv4 + ARM7MemTimings) cycle accounting
# ---------------------------------------------------------------------------

@test
def test_arm7_alu_and_shift_cycles():
    H.clear_events()
    H.mt7 = {0x00: [2, 3, 5, 4], 0x02: [3, 4, 7, 6]}
    addr = 0x00100000
    # ARM ALU: row[3] = 4.
    regs = base_regs(addr, r1=2, r2=3)
    _, out = compile_and_run([enc_dp(0x4, rd=0, rn=1, rm=2)], regs, 0x13, addr=addr, cpu=1)
    eq(out["cycles"], 4, "ARM7 ARM ALU cycles = row[S32]")
    eq(out["codecycles"], 4, "ARM7 CodeCycles diagnostic")
    # ARM reg-shift ALU: AddCycles_CI(1) => row[N32] 5 + 1 = 6.
    word = enc_dp_shift(0x4, rd=0, rn=1, rm=2, shift_type=0, rs=3)
    regs = base_regs(addr, r1=2, r2=3, r3=1)
    _, out = compile_and_run([word], regs, 0x13, addr=addr, cpu=1)
    eq(out["cycles"], 6, "ARM7 ARM reg-shift cycles (5+1)")
    # Thumb ALU: row[S16] = 3 (thumb index 1).
    taddr = 0x00100000
    regs = base_regs(taddr, thumb=True)
    _, out = compile_and_run([t_fmt3(0, 0, 1)], regs, 0x20 | 0x13, thumb=True,
                             addr=taddr, cpu=1)
    eq(out["cycles"], 3, "ARM7 Thumb ALU cycles = row[S16]")
    eq(out["codecycles"], 3, "ARM7 Thumb CodeCycles diagnostic")
    # Thumb register shift: row[N16] 2 + 1 = 3.
    tw = t_fmt4(2, 0, 1)  # LSLS r0, r1
    regs = base_regs(taddr, thumb=True, r0=1, r1=2)
    _, out = compile_and_run([tw], regs, 0x20 | 0x13, thumb=True, addr=taddr, cpu=1)
    eq(out["cycles"], 3, "ARM7 Thumb reg-shift cycles (2+1)")


@test
def test_arm7_multiply_cycles():
    H.clear_events()
    H.mt7 = {0x00: [2, 3, 5, 4]}
    addr = 0x00100000
    # ARM MUL: cc(row[3]=4) + variable internal from Rs old value.
    for rs_val in (0x00000012, 0x00001234, 0x00123456, 0x12345678, 0xFFFFFFFF, 0xFFFFFF80):
        word = enc_mul(rd=0, rm=1, rs=2, S=0)
        regs = base_regs(addr, r1=3, r2=rs_val)
        _, out = compile_and_run([word], regs, 0x13, addr=addr, cpu=1)
        exp = 5 + arm7_mul_internal(MUL_MUL, rs_val)
        eq(out["cycles"], exp, f"ARM7 MUL cycles rs={rs_val:#x}")
    # MLA adds one extra internal cycle; S=1 still uses variable count (no ARM9 3).
    word = enc_mla(rd=0, rm=1, rs=2, rn=3, S=1)
    regs = base_regs(addr, r1=3, r2=0x1234, r3=1)
    _, out = compile_and_run([word], regs, 0x13, addr=addr, cpu=1)
    eq(out["cycles"], 5 + arm7_mul_internal(MUL_MLA, 0x1234), "ARM7 MLA cycles")
    # Long multiplies: unsigned ignores sign-extension (2..5), signed matches MLA.
    for kind, mk in ((4, MUL_LONGU), (5, MUL_LONGU), (6, MUL_LONGS), (7, MUL_LONGS)):
        for rs_val in (0x12, 0x1234, 0x123456, 0x12345678, 0xFFFFFF80):
            word = enc_mull(kind, 1, 0, 2, 3, S=0)
            regs = base_regs(addr, r2=5, r3=rs_val)
            _, out = compile_and_run([word], regs, 0x13, addr=addr, cpu=1)
            eq(out["cycles"], 5 + arm7_mul_internal(mk, rs_val),
               f"ARM7 long mul kind={kind} rs={rs_val:#x}")
    # Thumb MUL: row[N16]=2 + variable based on old Rd (a).
    for a_val in (0x01, 0x0100, 0x010000, 0x01000000):
        tw = t_fmt4(0xD, 0, 1)  # MUL r0, r1
        taddr = 0x00100000
        regs = base_regs(taddr, thumb=True, r0=a_val, r1=3)
        _, out = compile_and_run([tw], regs, 0x20 | 0x13, thumb=True, addr=taddr, cpu=1)
        eq(out["cycles"], 2 + arm7_mul_internal(MUL_THUMB, a_val),
           f"ARM7 Thumb MUL cycles a={a_val:#x}")
        eq([c[0] for c in H.cycle_calls], [CYC_ARM7MUL], "ARM7 Thumb MUL op")

    # Rd aliasing Rs must still use the pre-instruction Rs for cycle timing.
    word = enc_mul(rd=2, rm=1, rs=2, S=0)
    regs = base_regs(addr, r1=3, r2=0x00000002)  # rs=2 -> internal 1
    _, out = compile_and_run([word], regs, 0x13, addr=addr, cpu=1)
    eq(out["cycles"], 5 + arm7_mul_internal(MUL_MUL, 2), "ARM7 MUL alias cycles")


@test
def test_arm7_memory_cycle_accounting():
    H.clear_events()
    H.mt7 = {0x00: [2, 3, 5, 4], 0x02: [3, 4, 7, 6], 0x03: [2, 2, 4, 4]}
    # Code in region 0x00 (not mainRAM), data in mainRAM 0x02.
    addr = 0x00100000
    regs = base_regs(addr, r0=0x02000010)
    # LDR: numC=row[N32]=5, numD=row(0x02)[N32]=7, CodeRegion!=2 -> numC++=6:
    # max(6+7-3=10, max(6,7)=7) = 10.
    _, out = compile_and_run([enc_ldr(1, 0)], regs, 0x13, addr=addr, cpu=1)
    eq(out["cycles"], 10, "ARM7 LDR CDI (code non-main, data mainRAM)")
    # STR: CodeRegion!=2 branch in AddCycles_CD does NOT increment numC:
    # max(5+7-3=9, max(5,7)=7) = 9.
    _, out = compile_and_run([enc_str(1, 0)], regs, 0x13, addr=addr, cpu=1)
    eq(out["cycles"], 9, "ARM7 STR CD (code non-main, data mainRAM)")
    # LDM two words: DataCycles = 7 + 6 = 13 -> numC=6 (load +1), max(6+13-3=16,...)=16.
    word = (0xE << 28) | 0x08900006
    _, out = compile_and_run([word], regs, 0x13, addr=addr, cpu=1)
    eq(out["cycles"], 16, "ARM7 LDM CDI sequential")
    eq(out["datacycles"], 13, "ARM7 LDM DataCycles")
    # Code in mainRAM (0x02) and data in mainRAM: CDI = numC+numD = 7+7 = 14.
    addr_main = 0x02000000
    regs = base_regs(addr_main, r0=0x02000010)
    _, out = compile_and_run([enc_ldr(1, 0)], regs, 0x13, addr=addr_main, cpu=1)
    eq(out["cycles"], 14, "ARM7 LDR both mainRAM (numC+numD)")
    # Non-main data (0x03): LDR else branch -> numC+numD+1 = 5+4+1=10.
    regs = base_regs(addr, r0=0x03000010)
    _, out = compile_and_run([enc_ldr(1, 0)], regs, 0x13, addr=addr, cpu=1)
    eq(out["cycles"], 10, "ARM7 LDR non-main data (+1 internal)")


# ---------------------------------------------------------------------------
# Branches / Thumb POP / SVC / exceptions
# ---------------------------------------------------------------------------

@test
def test_branch_and_thumb_pop_cycles():
    H.clear_events()
    H.region_cc9 = 3
    addr = 0x1000
    # ARM B to aligned target: JumpTo ARM does two CodeRead32 fetches -> 6.
    word = enc_branch(0x100, link=False)  # target 0x1000+8+0x100 = 0x1108
    regs = base_regs(addr)
    _, out = compile_and_run([word], regs, 0x13, addr=addr)
    eq(out["cycles"], 6, "ARM9 ARM B refill cycles")
    eq(out["regs"][15], 0x1108 + 4, "ARM B target")
    # ARM BL: same cycles, LR set.
    word = enc_branch(0x100, link=True)
    _, out = compile_and_run([word], regs, 0x13, addr=addr)
    eq(out["cycles"], 6, "ARM9 ARM BL cycles")
    eq(out["regs"][14], addr + 4, "BL LR")
    # ARM conditional B not taken: AddCycles_C only.
    word = enc_branch(0x100, cond=0x0)
    _, out = compile_and_run([word], regs, 0x13, addr=addr)
    eq(out["cycles"], 3, "ARM cond branch not-taken cycles")
    # ARM BX Rm to ARM target: JumpTo refill 6.
    regs = base_regs(addr, r3=0x2000)
    _, out = compile_and_run([enc_bx(3)], regs, 0x13, addr=addr)
    eq(out["cycles"], 6, "ARM9 BX cycles")
    # Thumb B to 4-aligned target (passes odd 0x1045): JumpTo Thumb addr&2==0 -> one fetch = 3.
    taddr = 0x1000
    tw = t_b(0x40)  # target 0x1044
    regs = base_regs(taddr, thumb=True)
    _, out = compile_and_run([tw], regs, 0x20 | 0x13, thumb=True, addr=taddr)
    eq(out["cycles"], 3, "ARM9 Thumb B aligned refill")
    eq(out["regs"][15], 0x1044 + 2, "Thumb B target")
    # Thumb B to target with bit1 set: JumpTo does two fetches -> 6.
    tw = t_b(0x3E)  # 0x1004+0x3E = 0x1042 (bit1 set)
    _, out = compile_and_run([tw], regs, 0x20 | 0x13, thumb=True, addr=taddr)
    eq(out["cycles"], 6, "ARM9 Thumb B bit1-set refill")
    # Thumb conditional branch not taken: AddCycles_C = 3.
    tw = t_bcond(0x0, 0x10)
    _, out = compile_and_run([tw], regs, 0x20 | 0x13, thumb=True, addr=taddr)  # Z=0
    eq(out["cycles"], 3, "Thumb cond branch not-taken cycles")
    # Thumb conditional branch taken: JumpTo refill only.
    _, out = compile_and_run([tw], regs, 0x40000000 | 0x20 | 0x13, thumb=True, addr=taddr)
    eq(out["cycles"], 3, "Thumb cond branch taken refill")
    # Thumb BL pair: first halfword AddCycles_C(3) + JumpTo refill(3) = 6.
    pair = t_bl_pair(0x40, bl=True)
    _, out = compile_and_run(pair, regs, 0x20 | 0x13, thumb=True, addr=taddr)
    eq(out["cycles"], 6, "Thumb BL pair cycles")
    eq(out["regs"][14], taddr + 5, "Thumb BL pair LR")
    # Thumb POP {r0, pc}: reads 2 words, JumpTo(refill), then AddCycles_CDI
    # using post-jump state (DataCycles = 5+2 = 7).
    H.mt9 = {0x02: (3, 5, 2)}
    H.memory[0x02000010] = 0x11111111
    H.memory[0x02000014] = 0x00001001  # Thumb target 0x1000
    regs = base_regs(taddr, thumb=True, r13=0x02000010)
    _, out = compile_and_run([t_pop(0x01, pc=True)], regs, 0x20 | 0x13, thumb=True, addr=taddr)
    # JumpTo target 0x1000 (1 fetch=3); AddCycles_CDI: R15=0x1002 (bit1 set) -> numC=0,
    # numD=7 -> max(0+7-6=1, max(0,7)=7) = 7. Total 3+7 = 10.
    eq(out["cycles"], 10, "Thumb POP {r0,pc} cycles")
    eq(out["regs"][15], 0x1002, "Thumb POP pc target")
    eq(out["regs"][13], 0x02000018, "Thumb POP SP")
    eq(out["datacycles"], 7, "Thumb POP DataCycles")
    # Thumb POP {r0, r1} (no PC): AddCycles_CDI with normal instruction pipeline
    # (R15=0x1004, bit1 clear, numC=3, numD=7) -> max(3+7-6=4, max(3,7)=7)=7.
    H.memory[0x02000010] = 0x11111111
    H.memory[0x02000014] = 0x22222222
    _, out = compile_and_run([t_pop(0x03)], regs, 0x20 | 0x13, thumb=True, addr=taddr)
    eq(out["cycles"], 7, "Thumb POP {r0,r1} CDI cycles")


@test
def test_svc_undefined_cp15_cycles_and_lr():
    H.clear_events()
    H.region_cc9 = 3
    addr = 0x1000
    # ARM SVC: LR = addr + 4 (A_SVC: R15-4), JumpTo vector ARM -> refill 6,
    # no AddCycles_C for the SVC instruction itself.
    regs = base_regs(addr)
    _, out = compile_and_run([enc_swi(0x11)], regs, 0x13, addr=addr)
    eq(out["regs"][14], addr + 4, "ARM SVC LR")
    eq(out["regs"][15], EXC_BASE + 0x08 + 4, "ARM SVC R15")
    eq(out["cycles"], 6, "ARM SVC refill cycles")
    eq(out["cpsr"] & 0x1F, 0x13, "ARM SVC mode")
    # Thumb SWI: LR = addr + 2, vector ARM refill 6.
    taddr = 0x1000
    regs = base_regs(taddr, thumb=True)
    _, out = compile_and_run([t_swi(5)], regs, 0x20 | 0x13, thumb=True, addr=taddr)
    eq(out["regs"][14], taddr + 2, "Thumb SWI LR")
    eq(out["regs"][15], EXC_BASE + 0x08 + 4, "Thumb SWI R15")
    eq(out["cycles"], 6, "Thumb SWI refill cycles")
    eq(out["cpsr"] & 0x20, 0, "Thumb SWI clears T")
    # Unsupported CP number on MRC: undefined exception, LR = addr + 4, refill 6,
    # and no MRC CI(3) cycle on the exception path.
    regs = base_regs(addr)
    _, out = compile_and_run([enc_cp("mrc", 7, 0, 0, rt=1)], regs, 0x13, addr=addr)
    eq(out["regs"][14], addr + 4, "undefined MRC LR")
    eq(out["regs"][15], EXC_BASE + 0x04 + 4, "undefined MRC R15")
    eq(out["cycles"], 6, "undefined MRC cycles (refill only)")
    eq(out["cpsr"] & 0x1F, 0x1B, "undefined mode")
    # CP15 MRC: A_MRC AddCycles_CI(3) = cc(3)+3 = 6, falls through.
    regs = base_regs(addr)
    _, out = compile_and_run([enc_cp("mrc", 15, 1, 0, rt=3)], regs, 0x13, addr=addr)
    eq(out["regs"][15], addr + 8, "MRC fallthrough")
    eq(out["regs"][3], 0xC0DE0000, "MRC read")
    eq(out["cycles"], 6, "MRC CI(3) cycles")
    eq([(c[0], c[1]) for c in H.cycle_calls], [(CYC_INTERNAL, 3)], "MRC helper op")
    # CP15 MCR: AddCycles_CI(2) = 5.
    regs = base_regs(addr, r2=0x55)
    _, out = compile_and_run([enc_cp("mcr", 15, 7, 10, rt=2, opc2=4)], regs, 0x13, addr=addr)
    eq(out["cycles"], 5, "MCR CI(2) cycles")
    eq([(c[0], c[1]) for c in H.cycle_calls], [(CYC_INTERNAL, 2)], "MCR helper op")
    # Predicated MCR with Z=0: helper not called, Code only.
    regs = base_regs(addr, r2=0x55)
    word = enc_cp("mcr", 15, 7, 10, rt=2, opc2=4, cond=0x0)
    _, out = compile_and_run([word], regs, 0x13, addr=addr)
    eq(out["cycles"], 3, "predicated-off MCR cycles")
    eq(H.special_calls, [], "predicated-off MCR skips helper")


# ---------------------------------------------------------------------------
# IRQ / Halted checkpoints and data-abort handoff
# ---------------------------------------------------------------------------

@test
def test_halt_and_irq_checkpoints():
    H.clear_events()
    H.region_cc9 = 3
    addr = 0x1000
    # STR r1,[r0] ; MOV r2,#5 ; MOV r3,#6 -- write triggers Halted at the MMIO.
    words = [enc_str(1, 0), enc_dp(0xD, rd=2, imm8=5, is_imm=True),
             enc_dp(0xD, rd=3, imm8=6, is_imm=True)]
    H.halt_on_write = 0x04000301
    regs = base_regs(addr, r0=0x04000301, r1=0x80)
    _, out = compile_and_run(words, regs, 0x13, addr=addr)
    eq(out["regs"][2], 0, "instruction after Halted not executed (r2)")
    eq(out["regs"][3], 0, "instruction after Halted not executed (r3)")
    eq(out["regs"][15], addr + 8, "R15 at checkpoint (next pipeline PC)")
    eq(out["instrcount"], 1, "InstrCount stops at checkpoint")
    eq(out["status"] & ST_HALTED, ST_HALTED, "Halted status visible")
    eq(out["cycles"], 4, "only executed instruction cycles counted")

    # Unmasked pending IRQ: checkpoint exits after the triggering instruction.
    H.clear_events()
    H.irq_on_write = 0x04000210
    regs = base_regs(addr, r0=0x04000210, r1=1)
    _, out = compile_and_run(words, regs, 0x13, addr=addr)  # I clear
    eq(out["regs"][2], 0, "instruction after IRQ not executed")
    eq(out["regs"][15], addr + 8, "R15 at IRQ checkpoint")
    eq(out["instrcount"], 1, "InstrCount at IRQ checkpoint")
    eq(out["status"] & ST_IRQ, ST_IRQ, "IRQ status visible")

    # Masked pending IRQ (CPSR.I set): interpreter continues; block must not exit.
    H.clear_events()
    H.irq_on_write = 0x04000210
    regs = base_regs(addr, r0=0x04000210, r1=1)
    _, out = compile_and_run(words, regs, 0x13 | 0x80, addr=addr)
    eq(out["regs"][2], 5, "masked IRQ continues (r2)")
    eq(out["regs"][3], 6, "masked IRQ continues (r3)")
    eq(out["instrcount"], 3, "masked IRQ executes whole block")
    eq(out["cycles"], 10, "masked IRQ counts all instructions (4+3+3)")

    # Pending IRQ already active while a helper-only instruction runs: SpecialHelper
    # refreshes Status, checkpoint exits after the MRS.
    H.clear_events()
    H.irq_pending = True
    word = ((0xE << 28) | 0x010F0000 | (3 << 12)) & 0xFFFFFFFF  # MRS r3, CPSR
    words = [word, enc_dp(0xD, rd=2, imm8=5, is_imm=True)]
    regs = base_regs(addr)
    _, out = compile_and_run(words, regs, 0x13, addr=addr)  # I clear
    eq(out["regs"][2], 0, "instruction after MRS not executed")
    eq(out["instrcount"], 1, "InstrCount stops after MRS")
    eq(out["cycles"], 3, "MRS cycles counted")
    eq(out["status"] & ST_IRQ, ST_IRQ, "IRQ status visible after MRS")


@test
def test_data_abort_handoff():
    H.clear_events()
    H.region_cc9 = 3
    H.mt9 = {0x02: (3, 5, 2)}
    addr = 0x1000
    # ARM LDR r1,[r0] then MOV r2,#5: read aborts -> exception state handed
    # back, load/writeback/cycle-completion skipped, block exits.
    H.abort_read_addr = 0x02000000
    words = [enc_ldr(1, 0), enc_dp(0xD, rd=2, imm8=5, is_imm=True)]
    regs = base_regs(addr, r0=0x02000000, r1=0xDEADBEEF)
    _, out = compile_and_run(words, regs, 0x13, addr=addr)
    assert H.abort_occurred, "abort model fired"
    eq(out["regs"][1], 0xDEADBEEF, "aborted load does not write Rd")
    eq(out["regs"][2], 0, "instruction after abort not executed")
    eq(out["regs"][14], (addr + 8) & 0xFFFFFFFF, "ARM data abort LR = pipeline PC + 0")
    eq(out["regs"][15], EXC_BASE + 0x10 + 4, "data abort R15 vector")
    eq(out["cpsr"] & 0x1F, 0x17, "data abort mode")
    eq(out["cpsr"] & 0x20, 0, "data abort clears T")
    eq(out["status"] & (ST_ABORT | ST_EXIT), ST_ABORT | ST_EXIT, "DataAbort status")
    eq(out["instrcount"], 1, "InstrCount includes aborting instruction")
    eq(out["cycles"], 6, "aborting instruction omits CDI; JumpTo refill counted")
    eq(H.cycle_calls, [], "no CycleHelper call on abort path")

    # ARM STR with pre-index writeback: abort suppresses writeback and later ops.
    H.clear_events()
    H.abort_write_addr = 0x02000004
    word = enc_str(1, 0, imm12=4, pre=True, wb=True)
    words = [word, enc_dp(0xD, rd=2, imm8=5, is_imm=True)]
    regs = base_regs(addr, r0=0x02000000, r1=0x12345678)
    _, out = compile_and_run(words, regs, 0x13, addr=addr)
    eq(out["regs"][0], 0x02000000, "aborted store suppresses writeback")
    eq(out["regs"][2], 0, "instruction after abort not executed")
    eq(out["regs"][14], (addr + 8) & 0xFFFFFFFF, "ARM data abort store LR")
    eq(out["regs"][15], EXC_BASE + 0x10 + 4, "store abort R15")
    eq(out["status"] & ST_ABORT, ST_ABORT, "store abort status")

    # Thumb LDR at addr 0x1002: pipeline PC = addr + 4; DataAbort LR = R15 + 4.
    H.clear_events()
    H.abort_read_addr = 0x02000000
    taddr = 0x1002
    # Thumb LDR r1,[r0] immediate offset 0 = 0x6801
    tw = 0x6801
    words = [tw, t_fmt3(0, 2, 5)]
    regs = base_regs(taddr, thumb=True, r0=0x02000000, r1=0xDEADBEEF)
    _, out = compile_and_run(words, regs, 0x20 | 0x13, thumb=True, addr=taddr)
    eq(out["regs"][1], 0xDEADBEEF, "Thumb aborted load does not write Rd")
    eq(out["regs"][2], 0, "Thumb instruction after abort not executed")
    eq(out["regs"][14], (taddr + 4 + 4) & 0xFFFFFFFF, "Thumb data abort LR")
    eq(out["regs"][15], EXC_BASE + 0x10 + 4, "Thumb abort R15 vector")
    eq(out["cpsr"] & 0x1F, 0x17, "Thumb abort mode")
    eq(out["cpsr"] & 0x20, 0, "Thumb abort clears T")
    eq(out["status"] & ST_ABORT, ST_ABORT, "Thumb abort status")

    # Normal LDR still completes, including writeback and CDI cycle accounting.
    H.clear_events()
    H.mt9 = {0x02: (3, 5, 2)}
    H.memory[0x02000014] = 0xCAFEBABE
    words = [enc_ldr(1, 0, imm12=4, pre=True, wb=True),
             enc_dp(0xD, rd=2, imm8=5, is_imm=True)]
    regs = base_regs(addr, r0=0x02000010)
    _, out = compile_and_run(words, regs, 0x13, addr=addr)
    eq(out["regs"][1], 0xCAFEBABE, "normal LDR value")
    eq(out["regs"][0], 0x02000014, "normal LDR writeback")
    eq(out["regs"][2], 5, "instruction after normal LDR executes")
    eq(out["regs"][15], addr + 8 + 4, "normal fallthrough R15")
    eq(out["cycles"], 5 + 3, "normal LDR CDI + next ALU cycles")
    eq(out["instrcount"], 2, "InstrCount normal block")


def main():
    for fn in TESTS:
        name = fn.__name__
        try:
            fn()
            print(f"PASS {name}")
        except Exception as ex:
            FAILURES.append((name, str(ex)))
            print(f"FAIL {name}: {ex}")
    total = sum(len(t) for t in [range(0)])
    print("-" * 60)
    print(f"Tests: {len(TESTS) - len(FAILURES)} passed, {len(FAILURES)} failed")
    if FAILURES:
        print("FAILURES:")
        for name, msg in FAILURES:
            print(f"  - {name}: {msg}")
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
