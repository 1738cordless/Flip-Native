#!/usr/bin/env python3
"""Phase 6 Unicorn differential tests for StaticAotCodegen.

Compiles guest ARM / Thumb-1 / Thumb BL-pair blocks through the real C++
codegen (tests/static_aot_bridge.cpp), executes the emitted AArch64 machine
code on Unicorn AArch64 with a model of the StaticCpuState runtime helpers
(MemoryHelper, ShiftHelper using the real StaticAotAlu.h C++ code, and
SpecialHelper mirroring melonDS's SVC/MRS/MSR/MRC/MCR paths), and compares
architectural state against Unicorn's ARM core (ARMv7 reference for the pure
instruction subset) or against explicit melonDS-verified expectations where the
core's behaviour is architecture-version specific.
"""
import ctypes
import os
import random
import struct
import subprocess
import sys
from pathlib import Path

from unicorn import Uc, UcError, UC_ARCH_ARM64, UC_ARCH_ARM, UC_MODE_ARM, UC_MODE_THUMB, UC_HOOK_CODE
from unicorn.arm64_const import (UC_ARM64_REG_PC, UC_ARM64_REG_SP, UC_ARM64_REG_X0, UC_ARM64_REG_X1,
                                 UC_ARM64_REG_X2, UC_ARM64_REG_X3, UC_ARM64_REG_X4, UC_ARM64_REG_X30)
from unicorn.arm_const import (UC_ARM_REG_CPSR, UC_ARM_REG_R0, UC_ARM_REG_R1, UC_ARM_REG_R2,
                               UC_ARM_REG_R3, UC_ARM_REG_R4, UC_ARM_REG_R5, UC_ARM_REG_R6,
                               UC_ARM_REG_R7, UC_ARM_REG_R8, UC_ARM_REG_R9, UC_ARM_REG_R10,
                               UC_ARM_REG_R11, UC_ARM_REG_R12, UC_ARM_REG_R13, UC_ARM_REG_R14)

ROOT = Path(__file__).resolve().parents[1]
CPP = ROOT / "android/app/src/main/cpp"
DLL = Path(os.environ.get("TMPDIR", "E:/Hermes/profiles/coder/cache/scratch")) / "flip_static_aot_diff_test.dll"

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
lib.aot_state_size.restype = ctypes.c_uint32
lib.aot_shift_operand.restype = ctypes.c_uint32
lib.aot_shift_operand.argtypes = [ctypes.c_uint32, ctypes.c_uint32, ctypes.c_uint32,
                                  ctypes.c_uint32, ctypes.POINTER(ctypes.c_uint32)]

CODE, STATE, HELPER, STOP = 0x100000, 0x200000, 0x300000, 0x400000
STATE_BYTES = 128
MEMHELPER_ADDR = HELPER
SHIFTHELPER_ADDR = HELPER + 4
SPECIALHELPER_ADDR = HELPER + 8
CYCLEHELPER_ADDR = HELPER + 12

# Runtime helper ABI constants (lock-step with StaticAotRuntime.h / StaticAotAlu.h).
READ8, READ16, READ32, READ32S = 0, 1, 2, 3
WRITE8, WRITE16, WRITE32, WRITE32S = 4, 5, 6, 7
COMPLETE_LOAD, COMPLETE_STORE = 8, 9
SPEC_SVC, SPEC_MRS, SPEC_MSR, SPEC_MRC, SPEC_MCR, SPEC_JUMP = 0, 1, 2, 3, 4, 5
CYC_CODE, CYC_INTERNAL, CYC_DATALOAD, CYC_DATASTORE, CYC_ARM7MUL, CYC_DATALOAD_POSTJUMP = 0, 1, 2, 3, 4, 5
EXC_BASE = 0x00000018  # modeled ARM ExceptionBase for special-helper tests

AARCH64_CC = {
    "EQ": 0, "NE": 1, "CS": 2, "CC": 3, "MI": 4, "PL": 5, "VS": 6, "VC": 7,
    "HI": 8, "LS": 9, "GE": 10, "LT": 11, "GT": 12, "LE": 13, "AL": 14,
}


def compile_block(words, thumb=False, addr=0x1000, cpu=0):
    fmt = "<" + ("H" if thumb else "I") * len(words)
    guest = struct.pack(fmt, *words)
    out = ctypes.create_string_buffer(1 << 16)
    size = ctypes.c_uint32()
    consumed = ctypes.c_uint32()
    instrs = ctypes.c_uint32()
    memops = ctypes.c_uint32()
    ok = lib.aot_compile_cpu(guest, len(guest), addr, int(thumb), cpu, out, len(out),
                             ctypes.byref(size), ctypes.byref(consumed),
                             ctypes.byref(instrs), ctypes.byref(memops))
    return {
        "ok": ok == 1, "rc": ok, "bytes": consumed.value, "instrs": instrs.value,
        "memops": memops.value, "host": bytes(out.raw[:size.value]) if ok == 1 else b"",
    }


def put16(words):
    return words


class SpecialModel:
    """Model of StaticSpecialTrampoline (melonDS A_SVC/T_SVC, A_MRS, A_MSR_*,
    A_MRC/A_MCR/A_UNK). Tracks SPSR slots and CP15 registers per run."""

    def __init__(self):
        self.reset()

    def reset(self):
        self.spsr = {}
        self.cp15 = {}
        self.cp15_writes = []
        self.calls = []
        self.jumps = []

    def run(self, regs, cpsr, op, raw, pc_addr):
        regs = list(regs)
        thumb = (cpsr & 0x20) != 0
        self.calls.append((op, raw, pc_addr))
        if op == SPEC_SVC:
            old = cpsr
            cpsr = (cpsr & ~0xBF) | 0x93
            self.spsr["svc"] = old
            # A_SVC / T_SVC: R14 = R15 - 4 (ARM) / R15 - 2 (Thumb)
            regs[14] = (pc_addr + (2 if thumb else 4)) & 0xFFFFFFFF
            regs[15] = (EXC_BASE + 0x08 + 4) & 0xFFFFFFFF  # ARM state vector
            return regs, cpsr, 1
        if op == SPEC_JUMP:
            # cpu->JumpTo(target) interworking; state->R15 already holds pipeline PC.
            target = raw & 0xFFFFFFFF
            if target & 1:
                addr = target & ~1
                regs[15] = (addr + 2) & 0xFFFFFFFF
                cpsr = (cpsr | 0x20) & 0xFFFFFFFF
            else:
                addr = target & ~3
                regs[15] = (addr + 4) & 0xFFFFFFFF
                cpsr = cpsr & ~0x20 & 0xFFFFFFFF
            self.jumps.append((target, pc_addr))
            return regs, cpsr, 0
        if op == SPEC_MRS:
            if raw & (1 << 22):
                psr = self.spsr.get("cur", 0)
            else:
                psr = cpsr
            regs[(raw >> 12) & 0xF] = psr
            return regs, cpsr, 0
        if op == SPEC_MSR:
            oldpsr = cpsr
            mask = 0
            if raw & (1 << 16): mask |= 0x000000FF
            if raw & (1 << 17): mask |= 0x0000FF00
            if raw & (1 << 18): mask |= 0x00FF0000
            if raw & (1 << 19): mask |= 0xFF000000
            if not (raw & (1 << 22)): mask &= 0xFFFFFFDF
            if (cpsr & 0x1F) == 0x10: mask &= 0xFFFFFF00
            if raw & (1 << 25):
                imm8 = raw & 0xFF
                rot = (raw >> 7) & 0x1E
                val = ((imm8 >> rot) | (imm8 << (32 - rot))) & 0xFFFFFFFF if rot else imm8
            else:
                val = regs[raw & 0xF]
            val |= 0x00000010
            cpsr = ((cpsr & ~mask) | (val & mask)) & 0xFFFFFFFF
            return regs, cpsr, 0
        # MRC / MCR
        if (cpsr & 0x1F) == 0x10:
            return self._undefined(regs, cpsr, thumb, pc_addr)
        cp = (raw >> 8) & 0xF
        cn = (raw >> 16) & 0xF
        cm = raw & 0xF
        cpinfo = (raw >> 5) & 0x7
        rt = (raw >> 12) & 0xF
        # Model is ARM9-centric: CP15 present, others fall to the undefined
        # exception path (mirrors A_MRC/A_MCR else branch).
        if cp == 15:
            key = (cn << 8) | (cm << 4) | cpinfo
            if op == SPEC_MRC:
                regs[rt] = self.cp15.get(key, 0xC0DE0000 | (key & 0xFFFF))
                return regs, cpsr, 0
            self.cp15[key] = regs[rt]
            self.cp15_writes.append((key, regs[rt]))
            return regs, cpsr, 0
        return self._undefined(regs, cpsr, thumb, pc_addr)

    def _undefined(self, regs, cpsr, thumb, pc_addr):
        old = cpsr
        cpsr = ((cpsr & ~0xBF) | 0x9B) & 0xFFFFFFFF
        # A_UNK / T_UNK: R14 = R15 - 4 (ARM) / R15 - 2 (Thumb)
        regs[14] = (pc_addr + (2 if thumb else 4)) & 0xFFFFFFFF
        regs[15] = (EXC_BASE + 0x04 + 4) & 0xFFFFFFFF
        return regs, cpsr, 1


class Harness:
    def __init__(self):
        self.uc = Uc(UC_ARCH_ARM64, UC_MODE_ARM)
        for base in (CODE, STATE, HELPER, STOP):
            self.uc.mem_map(base, 0x10000 if base == CODE else 0x1000)
        self.uc.mem_write(HELPER, struct.pack("<IIII", 0xD65F03C0, 0xD65F03C0, 0xD65F03C0, 0xD65F03C0))
        self.uc.mem_write(STOP, struct.pack("<I", 0xD65F03C0))
        self.uc.hook_add(UC_HOOK_CODE, self._on_mem, begin=MEMHELPER_ADDR, end=MEMHELPER_ADDR)
        self.uc.hook_add(UC_HOOK_CODE, self._on_shift, begin=SHIFTHELPER_ADDR, end=SHIFTHELPER_ADDR)
        self.uc.hook_add(UC_HOOK_CODE, self._on_special, begin=SPECIALHELPER_ADDR, end=SPECIALHELPER_ADDR)
        self.uc.hook_add(UC_HOOK_CODE, self._on_cycle, begin=CYCLEHELPER_ADDR, end=CYCLEHELPER_ADDR)
        self.uc.hook_add(UC_HOOK_CODE, lambda u, a, s, d: u.emu_stop(), begin=STOP, end=STOP)
        self.memory = {}
        self.calls = []
        self.cycle_calls = []
        self.code_cost = 1
        self.data_cost = 0
        self.special = SpecialModel()
        self.shift_calls = 0
        self.run_count = 0

    def _read_mem(self, addr, size):
        return sum(self.memory.get((addr + i) & 0xFFFFFFFF, 0) << (8 * i) for i in range(size))

    def _write_mem(self, addr, value, size):
        for i in range(size):
            self.memory[(addr + i) & 0xFFFFFFFF] = (value >> (8 * i)) & 0xFF

    def _read_state(self):
        raw = self.uc.mem_read(STATE, STATE_BYTES)
        vals = struct.unpack("<16I4I5Q2I", raw)
        return list(vals[:16]), vals[16], list(vals[17:21]), vals[21:]

    def _write_back(self, regs, cpsr):
        raw = bytearray(self.uc.mem_read(STATE, STATE_BYTES))
        struct.pack_into("<16I", raw, 0, *[r & 0xFFFFFFFF for r in regs])
        struct.pack_into("<I", raw, 64, cpsr & 0xFFFFFFFF)
        self.uc.mem_write(STATE, bytes(raw))

    def _set_status(self, status, data_cycles=None):
        raw = bytearray(self.uc.mem_read(STATE, STATE_BYTES))
        struct.pack_into("<I", raw, 120, status & 0xFFFFFFFF)
        if data_cycles is not None:
            struct.pack_into("<I", raw, 124, data_cycles & 0xFFFFFFFF)
        self.uc.mem_write(STATE, bytes(raw))

    def _return(self, result):
        self.uc.reg_write(UC_ARM64_REG_X0, result & 0xFFFFFFFF)
        self.uc.reg_write(UC_ARM64_REG_PC, self.uc.reg_read(UC_ARM64_REG_X30))

    def _on_mem(self, uc, address, size, _):
        op = uc.reg_read(UC_ARM64_REG_X1) & 0xFFFFFFFF
        addr = uc.reg_read(UC_ARM64_REG_X2) & 0xFFFFFFFF
        value = uc.reg_read(UC_ARM64_REG_X3) & 0xFFFFFFFF
        instr_addr = uc.reg_read(UC_ARM64_REG_X4) & 0xFFFFFFFF
        self.calls.append((op, addr, value, instr_addr))
        self._set_status(0, self.data_cost)
        if op in (READ8, READ16, READ32, READ32S):
            width = (1, 2, 4, 4)[op]
            if width == 4:
                raw = self._read_mem(addr & ~3, 4)
                shift = (addr & 3) * 8
                result = raw if shift == 0 else ((raw >> shift) | (raw << (32 - shift))) & 0xFFFFFFFF
            else:
                result = self._read_mem(addr, width)
            self._return(result)
        elif op in (WRITE8, WRITE16, WRITE32, WRITE32S):
            width = (1, 2, 4, 4)[op - WRITE8]
            self._write_mem(addr, value, width)
            self._return(0)
        else:
            self._return(0)

    def _on_cycle(self, uc, address, size, _):
        op = uc.reg_read(UC_ARM64_REG_X1) & 0xFFFFFFFF
        a1 = uc.reg_read(UC_ARM64_REG_X2) & 0xFFFFFFFF
        a2 = uc.reg_read(UC_ARM64_REG_X3) & 0xFFFFFFFF
        instr_addr = uc.reg_read(UC_ARM64_REG_X4) & 0xFFFFFFFF
        self.cycle_calls.append((op, a1, a2, instr_addr))
        raw = bytearray(uc.mem_read(STATE, STATE_BYTES))
        cpsr = struct.unpack_from("<I", raw, 64)[0]
        cycles = struct.unpack_from("<i", raw, 68)[0]
        thumb = (cpsr & 0x20) != 0
        cc = 0 if (thumb and (instr_addr & 2)) else self.code_cost
        if op == CYC_CODE:
            add = cc
        elif op == CYC_INTERNAL:
            add = cc + a1
        elif op == CYC_DATALOAD:
            add = max(cc + self.data_cost - 6, max(cc, self.data_cost))
        elif op == CYC_DATASTORE:
            add = max(cc + self.data_cost - 6, max(cc, self.data_cost))
        elif op == CYC_DATALOAD_POSTJUMP:
            add = self.data_cost
        elif op == CYC_ARM7MUL:
            v = a2
            if a1 == 4:
                add = 4 if (v & 0xFF000000) else 3 if (v & 0x00FF0000) else 2 if (v & 0x0000FF00) else 1
            elif a1 in (0, 1, 3):
                if (v & 0xFFFFFF00) in (0, 0xFFFFFF00): mul = 1
                elif (v & 0xFFFF0000) in (0, 0xFFFF0000): mul = 2
                elif (v & 0xFF000000) in (0, 0xFF000000): mul = 3
                else: mul = 4
                add = cc + mul + (1 if a1 in (1, 3) else 0)
            else:
                if (v & 0xFFFFFF00) == 0: mul = 2
                elif (v & 0xFFFF0000) == 0: mul = 3
                elif (v & 0xFF000000) == 0: mul = 4
                else: mul = 5
                add = cc + mul
        else:
            add = 0
        struct.pack_into("<i", raw, 68, (cycles + add) & 0xFFFFFFFF if cycles + add < 0x80000000 else cycles + add - 0x100000000)
        struct.pack_into("<I", raw, 72, cc & 0xFFFFFFFF)
        uc.mem_write(STATE, bytes(raw))
        self._return(0)

    def _on_shift(self, uc, address, size, _):
        op = uc.reg_read(UC_ARM64_REG_X1) & 0xFFFFFFFF
        value = uc.reg_read(UC_ARM64_REG_X2) & 0xFFFFFFFF
        amount = uc.reg_read(UC_ARM64_REG_X3) & 0xFFFFFFFF
        raw = uc.mem_read(STATE, STATE_BYTES)
        cpsr = struct.unpack_from("<I", raw, 64)[0]
        out = ctypes.c_uint32()
        result = lib.aot_shift_operand(cpsr, op, value, amount, ctypes.byref(out))
        raw = bytearray(uc.mem_read(STATE, STATE_BYTES))
        struct.pack_into("<I", raw, 64, out.value)
        uc.mem_write(STATE, bytes(raw))
        self.shift_calls += 1
        self._return(result)

    def _on_special(self, uc, address, size, _):
        op = uc.reg_read(UC_ARM64_REG_X1) & 0xFFFFFFFF
        raw_instr = uc.reg_read(UC_ARM64_REG_X2) & 0xFFFFFFFF
        pc_addr = uc.reg_read(UC_ARM64_REG_X3) & 0xFFFFFFFF
        regs, cpsr, _, _ = self._read_state()
        regs, cpsr, took_exc = self.special.run(regs, cpsr, op, raw_instr, pc_addr)
        self._write_back(regs, cpsr)
        self._set_status(0)
        self._return(took_exc)

    def run(self, host, regs, cpsr, instr_count=0):
        self.calls.clear()
        self.shift_calls = 0
        assert len(host) > 0 and len(host) % 4 == 0
        self.uc.mem_write(CODE, host)
        try:
            self.uc.ctl_remove_cache(CODE, CODE + 0x10000)
        except Exception:
            pass
        regs = [r & 0xFFFFFFFF for r in regs]
        self.calls.clear()
        self.cycle_calls.clear()
        self.special.jumps.clear()
        st = struct.pack("<16I4I5Q2I", *regs, cpsr & 0xFFFFFFFF, 0, 0, instr_count & 0xFFFFFFFF,
                         0, MEMHELPER_ADDR, SHIFTHELPER_ADDR, SPECIALHELPER_ADDR,
                         CYCLEHELPER_ADDR, 0, 0)
        self.uc.mem_write(STATE, st)
        self.uc.reg_write(UC_ARM64_REG_X0, STATE)
        self.uc.reg_write(UC_ARM64_REG_X30, STOP)
        self.uc.reg_write(UC_ARM64_REG_SP, STATE + 0x800)
        self.uc.emu_start(CODE, 0)
        raw = self.uc.mem_read(STATE, STATE_BYTES)
        regs_out, cpsr_out, ints, _ptrs = self._read_state()
        status, datacycles = struct.unpack_from("<II", raw, 120)
        self.run_count += 1
        return {"regs": regs_out, "cpsr": cpsr_out,
                "cycles": struct.unpack_from("<i", raw, 68)[0],
                "codecycles": struct.unpack_from("<i", raw, 72)[0],
                "instrcount": ints[3], "status": status, "datacycles": datacycles}


# ---------------------------------------------------------------------------
# Unicorn ARM / Thumb reference
# ---------------------------------------------------------------------------
ARM_REGS = [UC_ARM_REG_R0, UC_ARM_REG_R1, UC_ARM_REG_R2, UC_ARM_REG_R3, UC_ARM_REG_R4,
            UC_ARM_REG_R5, UC_ARM_REG_R6, UC_ARM_REG_R7, UC_ARM_REG_R8, UC_ARM_REG_R9,
            UC_ARM_REG_R10, UC_ARM_REG_R11, UC_ARM_REG_R12, UC_ARM_REG_R13, UC_ARM_REG_R14]
REF_BASE = 0x40000


class ArmRef:
    def __init__(self, thumb=False):
        self.thumb = thumb
        self.mu = Uc(UC_ARCH_ARM, UC_MODE_THUMB if thumb else UC_MODE_ARM)
        self.mu.mem_map(REF_BASE, 0x20000)

    def run_words(self, code_bytes, regs, cpsr_flags, until_len):
        mu = self.mu
        mu.mem_write(REF_BASE, code_bytes)
        for i in range(15):
            mu.reg_write(ARM_REGS[i], regs[i] & 0xFFFFFFFF)
        mu.reg_write(UC_ARM_REG_CPSR, cpsr_flags)
        try:
            mu.ctl_remove_cache(REF_BASE, REF_BASE + 0x1000)
        except Exception:
            pass
        begin = (REF_BASE | 1) if self.thumb else REF_BASE
        try:
            mu.emu_start(begin, REF_BASE + until_len)
        except UcError as ex:
            raise RuntimeError(f"unicorn reference failed: {ex}")
        out = [mu.reg_read(ARM_REGS[i]) & 0xFFFFFFFF for i in range(15)]
        return out, mu.reg_read(UC_ARM_REG_CPSR) & 0xFFFFFFFF

    def run(self, raw, regs, cpsr_flags):
        if self.thumb:
            cpsr = (cpsr_flags & 0xF0000000) | 0x20 | 0x13
            return self.run_words(struct.pack("<H", raw & 0xFFFF), regs, cpsr, 2)
        cpsr = (cpsr_flags & 0xF0000000) | 0x13
        return self.run_words(struct.pack("<I", raw & 0xFFFFFFFF), regs, cpsr, 4)


ref_arm = ArmRef(False)
ref_thumb = ArmRef(True)
H = Harness()


# ---------------------------------------------------------------------------
# Encoding helpers
# ---------------------------------------------------------------------------
OP_AND, OP_EOR, OP_SUB, OP_RSB = 0x0, 0x1, 0x2, 0x3
OP_ADD, OP_ADC, OP_SBC, OP_RSC = 0x4, 0x5, 0x6, 0x7
OP_TST, OP_TEQ, OP_CMP, OP_CMN = 0x8, 0x9, 0xA, 0xB
OP_ORR, OP_MOV, OP_BIC, OP_MVN = 0xC, 0xD, 0xE, 0xF
OP_NAMES = {0: "AND", 1: "EOR", 2: "SUB", 3: "RSB", 4: "ADD", 5: "ADC", 6: "SBC", 7: "RSC",
            8: "TST", 9: "TEQ", 10: "CMP", 11: "CMN", 12: "ORR", 13: "MOV", 14: "BIC", 15: "MVN"}
TEST_OPS = {OP_TST, OP_TEQ, OP_CMP, OP_CMN}
MOVE_OPS = {OP_MOV, OP_MVN}
SHIFT_LSL, SHIFT_LSR, SHIFT_ASR, SHIFT_ROR = 0, 1, 2, 3


def enc_dp(opcode, rd=0, rn=0, rm=0, imm8=0, rot=0, is_imm=False, S=0, cond=0xE):
    w = (cond << 28) | (int(is_imm) << 25) | (opcode << 21) | (S << 20)
    if opcode not in MOVE_OPS:
        w |= (rn << 16)
    w |= (rd << 12)
    if is_imm:
        w |= (rot << 8) | (imm8 & 0xFF)
    else:
        w |= rm
    return w & 0xFFFFFFFF


def enc_dp_shift(opcode, rd, rn, rm, shift_type, amount=0, S=0, cond=0xE, rs=None):
    w = (cond << 28) | (opcode << 21) | (S << 20)
    if opcode not in MOVE_OPS:
        w |= (rn << 16)
    w |= (rd << 12)
    w |= (shift_type << 5) | rm
    if rs is None:
        w |= ((amount & 0x1F) << 7)
    else:
        w |= (rs << 8) | (1 << 4)
    return w & 0xFFFFFFFF


def enc_mul(rd, rm, rs, S=0, cond=0xE):
    return ((cond << 28) | (S << 20) | (rd << 16) | (rs << 8) | 0x90 | rm) & 0xFFFFFFFF


def enc_mla(rd, rm, rs, rn, S=0, cond=0xE):
    return ((cond << 28) | (1 << 21) | (S << 20) | (rd << 16) | (rn << 12) | (rs << 8) |
            0x90 | rm) & 0xFFFFFFFF


def enc_mull(kind, rdhi, rdlo, rm, rs, S=0, cond=0xE):
    return ((cond << 28) | (kind << 21) | (S << 20) | (rdhi << 16) | (rdlo << 12) |
            (rs << 8) | 0x90 | rm) & 0xFFFFFFFF


def enc_mrs(rd, spsr=False, cond=0xE):
    return ((cond << 28) | 0x010F0000 | ((1 << 22) if spsr else 0) | (rd << 12)) & 0xFFFFFFFF


def enc_msr_reg(rm, mask, R=0, cond=0xE):
    return ((cond << 28) | 0x0120F000 | (R << 22) | (mask << 16) | rm) & 0xFFFFFFFF


def enc_msr_imm(imm8, rot, mask, R=0, cond=0xE):
    return ((cond << 28) | 0x0320F000 | (R << 22) | (mask << 16) | ((rot & 0xF) << 8) |
            (imm8 & 0xFF)) & 0xFFFFFFFF


def enc_cp(op, cp, cn, cm, rt, opc1=0, opc2=0, L=0, cond=0xE):
    # op: "mrc"/"mcr"
    lbit = 1 if op == "mrc" else 0
    return ((cond << 28) | 0x0E000010 | ((opc1 & 7) << 21) | (lbit << 20) | ((cn & 0xF) << 16) |
            ((rt & 0xF) << 12) | ((cp & 0xF) << 8) | ((opc2 & 7) << 5) | (cm & 0xF)) & 0xFFFFFFFF


def enc_swi(imm24, cond=0xE):
    return ((cond << 28) | 0x0F000000 | (imm24 & 0xFFFFFF)) & 0xFFFFFFFF


def enc_branch(offset, link=False, cond=0xE):
    return ((cond << 28) | ((0xB if link else 0xA) << 24) | ((offset >> 2) & 0xFFFFFF)) & 0xFFFFFFFF


def enc_bx(rm, link=False, cond=0xE):
    return ((cond << 28) | 0x012FFF10 | (0x20 if link else 0) | rm) & 0xFFFFFFFF


def t_fmt1(kind, rd, rm, imm5):
    return (0x0000 | (kind << 11) | ((imm5 & 0x1F) << 6) | ((rm & 7) << 3) | (rd & 7)) & 0xFFFF


def t_fmt3(op, rd, imm8):
    return (0x2000 | (op << 11) | ((rd & 7) << 8) | (imm8 & 0xFF)) & 0xFFFF


def t_fmt4(alu, rd, rm):
    return (0x4000 | (alu << 6) | ((rm & 7) << 3) | (rd & 7)) & 0xFFFF


def t_fmt5(op, rd, rm):
    return (0x4400 | (op << 8) | (((rd >> 3) & 1) << 7) | (((rm >> 3) & 1) << 6) |
            ((rm & 7) << 3) | (rd & 7)) & 0xFFFF


def t_bx(rm, link=False):
    return (0x4700 | (0x80 if link else 0) | (((rm >> 3) & 1) << 6) | ((rm & 7) << 3)) & 0xFFFF


def t_fmt12(sp, rd, imm8):
    return (0xA000 | (int(sp) << 11) | ((rd & 7) << 8) | (imm8 & 0xFF)) & 0xFFFF


def t_push(regs, lr=False):
    return (0xB400 | (0x100 if lr else 0) | (regs & 0xFF)) & 0xFFFF


def t_pop(regs, pc=False):
    return (0xBC00 | (0x100 if pc else 0) | (regs & 0xFF)) & 0xFFFF


def t_bcond(cond, offset):
    return (0xD000 | ((cond & 0xF) << 8) | ((offset >> 1) & 0xFF)) & 0xFFFF


def t_swi(imm8):
    return (0xDF00 | (imm8 & 0xFF)) & 0xFFFF


def t_bl_pair(delta, bl=True):
    hi = delta >> 12
    rem = delta - (hi << 12)
    hw1 = 0xF000 | (hi & 0x7FF)
    hw2 = (0xF800 if bl else 0xE800) | ((rem >> 1) & 0x7FF)
    return [hw1 & 0xFFFF, hw2 & 0xFFFF]


def put32(words):
    return b"".join(struct.pack("<I", w & 0xFFFFFFFF) for w in words)


def put16(words):
    return b"".join(struct.pack("<H", w & 0xFFFF) for w in words)


def flags_of(cpsr):
    return (cpsr >> 28) & 0xF


def cond_passed(cond, cpsr):
    n = (cpsr >> 31) & 1
    z = (cpsr >> 30) & 1
    c = (cpsr >> 29) & 1
    v = (cpsr >> 28) & 1
    table = {
        0x0: z == 1, 0x1: z == 0, 0x2: c == 1, 0x3: c == 0,
        0x4: n == 1, 0x5: n == 0, 0x6: v == 1, 0x7: v == 0,
        0x8: c == 1 and z == 0, 0x9: not (c == 1 and z == 0),
        0xA: n == v, 0xB: n != v, 0xC: z == 0 and n == v,
        0xD: z == 1 or n != v, 0xE: True,
    }
    return table.get(cond, False)


EDGE_VALUES = [0x00000000, 0x00000001, 0x00000002, 0x00000003, 0xFFFFFFFF, 0xFFFFFFFE,
               0x80000000, 0x7FFFFFFF, 0x80000001, 0x7FFFFFFE, 0x0000FFFF, 0xFFFF0000,
               0x12345678, 0xDEADBEEF, 0x55555555, 0xAAAAAAAA, 0x0000001F, 0x00000020,
               0x00000021, 0x0000FF00, 0x000000FF]


def rand_val(rng):
    if rng.random() < 0.6:
        return rng.choice(EDGE_VALUES)
    return rng.getrandbits(32)


TESTS = []
FAILURES = []
COUNTS = {"passed": 0, "failed": 0}


def test(fn):
    TESTS.append(fn)
    return fn


def check_eq(got, exp, what):
    if got != exp:
        raise AssertionError(f"{what}: got {got:#x} expected {exp:#x}")


def check(cond, what):
    if not cond:
        raise AssertionError(what)


def run_single(word, regs, cpsr, thumb=False, cpu=0, addr=0x1000, max_bytes=None):
    words = [word] if isinstance(word, int) else word
    blk = compile_block(words, thumb=thumb, addr=addr, cpu=cpu)
    assert blk["ok"], f"block rejected: {words} thumb={thumb}"
    regs_in = list(regs)
    out = H.run(blk["host"], regs_in, cpsr)
    return blk, out


def arm_single_diff(word, regs, nzcv, extra_cpsr=None, cpu=0, addr=0x1000):
    """Run one ARM instruction through codegen+Unicorn A64 and Unicorn ARM."""
    init = (nzcv << 28) | 0x80
    if extra_cpsr is not None:
        init = extra_cpsr
    regs = list(regs) + [0] * (16 - len(regs))
    regs[15] = addr + 4
    blk, out = run_single(word, regs, init, thumb=False, cpu=cpu, addr=addr)
    ref_regs, ref_cpsr = ref_arm.run(word, regs, nzcv << 28)
    for r in range(15):
        if out["regs"][r] != ref_regs[r]:
            raise AssertionError(
                f"ARM reg diff word={word:#010x} nzcv_in={nzcv:#x} R{r}: got "
                f"{out['regs'][r]:#010x} ref {ref_regs[r]:#010x} regs_in="
                f"{[hex(x) for x in regs[:8]]}")
    if flags_of(out["cpsr"]) != flags_of(ref_cpsr):
        raise AssertionError(
            f"ARM flags diff word={word:#010x} nzcv_in={nzcv:#x}: got "
            f"{flags_of(out['cpsr']):#x} ref {flags_of(ref_cpsr):#x} regs_in="
            f"{[hex(x) for x in regs[:8]]}")
    if (out["cpsr"] & 0x0FFFFFFF) != (init & 0x0FFFFFFF):
        raise AssertionError(f"CPSR non-flag bits changed: {out['cpsr']:#x} from {init:#x}")
    return blk, out, ref_regs, ref_cpsr


def thumb_single_diff(hw, regs, nzcv, addr=0x1000, cpu=0):
    regs = list(regs) + [0] * (16 - len(regs))
    regs[15] = addr + 2
    init = (nzcv << 28) | 0x20 | 0x80
    blk, out = run_single(hw, regs, init, thumb=True, cpu=cpu, addr=addr)
    ref_regs, ref_cpsr = ref_thumb.run(hw, regs, nzcv << 28)
    for r in range(15):
        if out["regs"][r] != ref_regs[r]:
            raise AssertionError(
                f"Thumb reg diff hw={hw:#06x} nzcv_in={nzcv:#x} R{r}: got "
                f"{out['regs'][r]:#010x} ref {ref_regs[r]:#010x} regs_in="
                f"{[hex(x) for x in regs[:8]]}")
    if flags_of(out["cpsr"]) != flags_of(ref_cpsr):
        raise AssertionError(
            f"Thumb flags diff hw={hw:#06x} nzcv_in={nzcv:#x}: got "
            f"{flags_of(out['cpsr']):#x} ref {flags_of(ref_cpsr):#x} regs_in="
            f"{[hex(x) for x in regs[:8]]}")
    if (out["cpsr"] & 0x0FFFFFFF) != (init & 0x0FFFFFFF):
        raise AssertionError(f"Thumb CPSR non-flag bits changed: {out['cpsr']:#x} from {init:#x}")
    return blk, out, ref_regs, ref_cpsr


# ---------------------------------------------------------------------------
# Tests
# ---------------------------------------------------------------------------

@test
def test_state_abi():
    check_eq(lib.aot_state_size(), STATE_BYTES, "StaticCpuState sizeof")


@test
def test_arm_shifted_alu_differential():
    """All data-processing ops with immediate-shift register operands (S=0/1)."""
    rng = random.Random(0x6A117001)
    addr = 0x1000
    total = 0
    amounts = [0, 1, 2, 7, 16, 30, 31]
    for opcode in sorted(OP_NAMES):
        is_test = opcode in TEST_OPS
        for stype in (SHIFT_LSL, SHIFT_LSR, SHIFT_ASR, SHIFT_ROR):
            for amount in amounts:
                for S in ([1] if is_test else [0, 1]):
                    for _ in range(2):
                        rd = rng.randrange(0, 13)
                        rn = rng.randrange(0, 13)
                        rm = rng.randrange(0, 13)
                        if is_test:
                            rd = 0
                        if opcode in MOVE_OPS:
                            rn = 0
                        word = enc_dp_shift(opcode, rd, rn, rm, stype, amount, S=S)
                        regs = [rand_val(rng) for _ in range(15)]
                        nzcv = rng.randrange(16)
                        arm_single_diff(word, regs, nzcv)
                        total += 1
    print(f"    [ARM shifted ALU differential: {total} cases]")


@test
def test_arm_shift_by_register_differential():
    """Register-shifted operands (LSL/LSR/ASR/ROR by Rs low 8 bits)."""
    rng = random.Random(0x6A117002)
    total = 0
    amounts = [0, 1, 5, 31, 32, 33, 63, 64, 127, 128, 255]
    for opcode in (OP_ADD, OP_SUB, OP_AND, OP_EOR, OP_ORR, OP_BIC, OP_MOV, OP_MVN,
                   OP_CMP, OP_TST, OP_TEQ, OP_CMN, OP_ADC, OP_SBC, OP_RSB, OP_RSC):
        is_test = opcode in TEST_OPS
        for stype in (SHIFT_LSL, SHIFT_LSR, SHIFT_ASR, SHIFT_ROR):
            for amount in amounts:
                for S in ([1] if is_test else [0, 1]):
                    rd = rng.randrange(0, 12)
                    rn = rng.randrange(0, 12)
                    rm = rng.randrange(0, 12)
                    rs = rng.randrange(0, 12)
                    if is_test:
                        rd = 0
                    if opcode in MOVE_OPS:
                        rn = 0
                    word = enc_dp_shift(opcode, rd, rn, rm, stype, S=S, rs=rs)
                    regs = [rand_val(rng) for _ in range(15)]
                    regs[rs] = amount | (rng.getrandbits(24) << 8)  # high bits ignored
                    nzcv = rng.randrange(16)
                    arm_single_diff(word, regs, nzcv)
                    total += 1
    print(f"    [ARM register-shift differential: {total} cases]")


@test
def test_arm_rrx_and_shifter_edges():
    """Exhaustive shifter-carry edge cases against Unicorn (RRX, LSR/ASR #32,
    ROR #0, LSL #0)."""
    rng = random.Random(0x6A117003)
    total = 0
    edge_regs = [0, 1, 0x80000000, 0x80000001, 0x7FFFFFFF, 0xFFFFFFFF, 0x0000FFFF]
    for opcode in (OP_MOV, OP_MVN, OP_MVN if False else OP_AND, OP_EOR, OP_ORR, OP_BIC,
                   OP_TST, OP_TEQ, OP_ADD, OP_ADC, OP_CMP):
        is_test = opcode in TEST_OPS
        for stype in (SHIFT_LSL, SHIFT_LSR, SHIFT_ASR, SHIFT_ROR):
            for amount in (0, 1, 31):
                for val in edge_regs:
                    for cbit in (0, 1):
                        for S in ([1] if is_test else [0, 1]):
                            rd = 3
                            rn = 4
                            rm = 5
                            if is_test:
                                rd = 0
                            if opcode in MOVE_OPS:
                                rn = 0
                            word = enc_dp_shift(opcode, rd, rn, rm, stype, amount, S=S)
                            regs = [0] * 16
                            regs[4] = 0x12345678
                            regs[5] = val
                            nzcv = (cbit << 1) | 0x5
                            arm_single_diff(word, regs, nzcv)
                            total += 1
    print(f"    [ARM shifter edge differential: {total} cases]")


@test
def test_arm_conditional_alu_differential():
    """All 16 condition codes with predicated ALU (register, immediate, shifted)."""
    rng = random.Random(0x6A117004)
    total = 0
    for cond in range(15):
        for opcode in (OP_ADD, OP_SUB, OP_ADC, OP_SBC, OP_AND, OP_ORR, OP_EOR, OP_BIC,
                       OP_MOV, OP_MVN, OP_CMP, OP_RSB, OP_RSC):
            for form in ("reg", "imm", "shift"):
                for nzcv in range(16):
                    rd = rng.randrange(0, 12)
                    rn = rng.randrange(0, 12)
                    rm = rng.randrange(0, 12)
                    rs = rng.randrange(0, 12)
                    S = rng.randrange(2) if opcode not in TEST_OPS else 1
                    if opcode in TEST_OPS:
                        rd = 0
                    if opcode in MOVE_OPS:
                        rn = 0
                    if form == "reg":
                        word = enc_dp(opcode, rd, rn, rm, S=S, cond=cond)
                    elif form == "imm":
                        word = enc_dp(opcode, rd, rn, imm8=rng.randrange(256),
                                      rot=rng.randrange(16), is_imm=True, S=S, cond=cond)
                    else:
                        word = enc_dp_shift(opcode, rd, rn, rm, rng.randrange(4),
                                            rng.randrange(32), S=S, cond=cond)
                    regs = [rand_val(rng) for _ in range(15)]
                    regs[rs] = rng.randrange(0, 40)
                    arm_single_diff(word, regs, nzcv)
                    total += 1
    print(f"    [ARM conditional ALU differential: {total} cases]")


@test
def test_arm_conditional_memory_and_mul():
    """Predicated MUL/MLA and memory ops execute only when the condition holds."""
    rng = random.Random(0x6A117005)
    total = 0
    for cond in list(range(15)):
        for nzcv in range(16):
            taken = cond_passed(cond, nzcv << 28)
            # MULS Rd, Rm, Rs predicated
            addr = 0x1000
            word = enc_mul(rd=2, rm=3, rs=4, S=1, cond=cond)
            regs = [0] * 16
            regs[2] = 0xCAFEBABE
            regs[3] = 3
            regs[4] = 5
            regs[15] = addr + 4
            init = (nzcv << 28) | 0x80
            blk, out = run_single(word, regs, init)
            if taken:
                check_eq(out["regs"][2], 15, "MUL taken result")
                check_eq(flags_of(out["cpsr"]), flags_of(ref_arm.run(word, regs, nzcv << 28)[1]),
                         "MUL taken flags")
            else:
                check_eq(out["regs"][2], 0xCAFEBABE, "MUL not taken preserves Rd")
                check_eq(out["cpsr"], init, "MUL not taken preserves CPSR")
            total += 1
    # Predicated load: LDREQ r1, [r0]; not taken must not touch memory.
    addr = 0x1000
    word = (0x0 << 28) | 0x05000000 | (1 << 24) | (1 << 20) | (0 << 16) | (1 << 12)  # LDREQ r1, [r0]
    regs = [0] * 16
    regs[0] = 0x2000
    regs[1] = 0x11111111
    regs[15] = addr + 4
    H.memory.clear()
    H._write_mem(0x2000, 0xABCD1234, 4)
    blk, out = run_single(word, regs, 0x00000080)  # Z clear -> not equal -> skipped
    check_eq(out["regs"][1], 0x11111111, "predicated-off LDR leaves Rd")
    check_eq(H.calls, [], "predicated-off LDR performs no bus access")
    blk, out = run_single(word, regs, 0x40000080)  # Z set -> taken
    check_eq(out["regs"][1], 0xABCD1234, "predicated-on LDR loads")
    check("LDR predicated cycle complete", len(H.calls) == 1 and len(H.cycle_calls) == 1)

    # Predicated PUSH (STMFD sp!, {r4, lr}) EQ: skipped when Z=0, executes when Z=1.
    push_eq = (0x0 << 28) | 0x092D4010
    regs = [0] * 16
    regs[4] = 0x12345678
    regs[14] = 0x87654321
    regs[13] = 0x7000
    regs[15] = addr + 4
    H.memory.clear()
    blk, out = run_single(push_eq, regs, 0x00000080)  # Z clear
    check_eq(out["regs"][13], 0x7000, "predicated-off PUSH leaves SP")
    check_eq(H.calls, [], "predicated-off PUSH no bus access")
    blk, out = run_single(push_eq, regs, 0x40000080)  # Z set
    check_eq(out["regs"][13], 0x6FF8, "predicated-on PUSH updates SP")
    check_eq(H._read_mem(0x6FF8, 4), 0x12345678, "predicated-on PUSH r4")
    check_eq(H._read_mem(0x6FFC, 4), 0x87654321, "predicated-on PUSH lr")
    print(f"    [ARM predicated MUL/memory: {total} MUL cases + LDR/PUSH predication]")


@test
def test_arm_mul_mla_differential():
    rng = random.Random(0x6A117006)
    total = 0
    for S in (0, 1):
        for _ in range(48):
            rm, rs, rd, rn = (rng.randrange(0, 13) for _ in range(4))
            regs = [rand_val(rng) for _ in range(15)]
            nzcv = rng.randrange(16)
            arm_single_diff(enc_mul(rd, rm, rs, S=S), regs, nzcv)
            arm_single_diff(enc_mla(rd, rm, rs, rn, S=S), regs, nzcv)
            total += 2
    # ARM7 core clears C on MULS/MLAS (melonDS A_MUL/A_MLA); ARM9 preserves it.
    addr = 0x1000
    word = enc_mul(rd=0, rm=1, rs=2, S=1)
    regs = [0] * 16
    regs[1] = 3
    regs[2] = 5
    regs[15] = addr + 4
    blk, out = run_single(word, regs, 0x20000080, thumb=False, cpu=0)
    check_eq(flags_of(out["cpsr"]), 0x2, "ARM9 MULS preserves C=1")
    blk, out = run_single(word, regs, 0x20000080, thumb=False, cpu=1)
    check_eq(flags_of(out["cpsr"]), 0x0, "ARM7 MULS clears C")
    print(f"    [ARM MUL/MLA differential + MULS carry model: {total} cases]")


@test
def test_arm_long_mul_differential():
    rng = random.Random(0x6A117007)
    total = 0
    for kind in (4, 5, 6, 7):
        for S in (0, 1):
            for _ in range(32):
                rdhi, rdlo = rng.sample(range(0, 13), 2)
                rm, rs = rng.randrange(0, 13), rng.randrange(0, 13)
                word = enc_mull(kind, rdhi, rdlo, rm, rs, S=S)
                regs = [rand_val(rng) for _ in range(15)]
                nzcv = rng.randrange(16)
                blk, out, ref_regs, ref_cpsr = arm_single_diff(word, regs, nzcv)
                # Unicorn's UMULLS/SMULLS carry handling differs from melonDS;
                # compare N/Z and results, and C only when S=0.
                if S == 1 and flags_of(out["cpsr"]) != flags_of(ref_cpsr):
                    check_eq(flags_of(out["cpsr"]) & 0xC, flags_of(ref_cpsr) & 0xC,
                             "long mul N/Z flags")
                total += 1
    print(f"    [ARM long-multiply differential: {total} cases]")


@test
def test_arm_long_mul_flag_details():
    """Explicit UMULL/UMLAL/SMULL/SMLAL flag checks (N=bit63, Z=64-bit zero, C)."""
    addr = 0x1000

    def run(word, regs, cpsr):
        regs = list(regs) + [0] * (16 - len(regs))
        regs[15] = addr + 4
        blk, out = run_single(word, regs, cpsr)
        return out

    # UMULL r1(hi), r0(lo), r2, r3 with 0xFFFFFFFF * 2 = 0x1FFFFFFFE
    out = run(enc_mull(4, 1, 0, 2, 3, S=1), [0, 0, 0xFFFFFFFF, 2], 0x00000080)
    check_eq(out["regs"][0], 0xFFFFFFFE, "UMULL lo")
    check_eq(out["regs"][1], 0x00000001, "UMULL hi")
    check_eq(flags_of(out["cpsr"]), 0x0, "UMULL flags N=0 Z=0")
    # 0x80000000 * 4 = 0x200000000 -> N=0
    out = run(enc_mull(4, 1, 0, 2, 3, S=1), [0, 0, 0x80000000, 4], 0x00000080)
    check_eq(out["regs"][1], 0x2, "UMULL hi 2")
    check_eq(flags_of(out["cpsr"]), 0x0, "UMULL N=0")
    # 0 * 0 = 0 -> Z=1, N=0
    out = run(enc_mull(4, 1, 0, 2, 3, S=1), [0, 0, 0, 0], 0x00000080)
    check_eq(flags_of(out["cpsr"]), 0x4, "UMULL Z=1")
    # SMULL -1 * 1 = 0xFFFFFFFFFFFFFFFF -> N=1
    out = run(enc_mull(6, 1, 0, 2, 3, S=1), [0, 0, 0xFFFFFFFF, 1], 0x00000080)
    check_eq(out["regs"][0], 0xFFFFFFFF, "SMULL lo")
    check_eq(out["regs"][1], 0xFFFFFFFF, "SMULL hi")
    check_eq(flags_of(out["cpsr"]), 0x8, "SMULL N=1")
    # UMLAL accumulates into RdHi:RdLo: 2*3 + (0x00000001_00000000) = 0x1_00000006
    out = run(enc_mull(5, 1, 0, 2, 3, S=0), [0x00000000, 0x00000001, 2, 3], 0x20000080)
    check_eq(out["regs"][0], 0x00000006, "UMLAL lo")
    check_eq(out["regs"][1], 0x00000001, "UMLAL hi")
    # SMLAL: -1 * 2 + 1 = -1 (0xFFFFFFFF_FFFFFFFF)
    out = run(enc_mull(7, 1, 0, 2, 3, S=0), [1, 0, 0xFFFFFFFF, 2], 0x20000080)
    check_eq(out["regs"][0], 0xFFFFFFFF, "SMLAL lo")
    check_eq(out["regs"][1], 0xFFFFFFFF, "SMLAL hi")
    # ARM7 clears C on long-multiply S ops; ARM9 preserves.
    out = run_single(enc_mull(4, 1, 0, 2, 3, S=1), [0, 0, 1, 1] + [0] * 11 + [addr + 4],
                     0x20000080, cpu=1)[1]
    check_eq(flags_of(out["cpsr"]), 0x0, "ARM7 UMULLS clears C")
    out = run_single(enc_mull(4, 1, 0, 2, 3, S=1), [0, 0, 1, 1] + [0] * 11 + [addr + 4],
                     0x20000080, cpu=0)[1]
    check_eq(flags_of(out["cpsr"]), 0x2, "ARM9 UMULLS preserves C")


@test
def test_arm_alu_pc_writes():
    """Rd == 15 with S == 0 writes PC and always enters ARM state (melonDS
    JumpTo(result & ~1)); conditional forms select taken/fall-through."""
    addr = 0x1000
    # MOV PC, LR
    regs = [0] * 16
    regs[14] = 0x00008000
    regs[15] = addr + 4
    blk, out = run_single(enc_dp(OP_MOV, rd=15, rm=14), regs, 0x00000080)
    check_eq(out["regs"][15], 0x00008004, "MOV PC,LR -> ARM target + 4")
    check_eq(out["cpsr"] & 0x20, 0, "T clear")
    check_eq(blk["instrs"], 1, "instr count")

    # MOV PC, LR with bit0 set in LR: result & ~1 then JumpTo -> ARM (aligned).
    regs[14] = 0x00008001
    blk, out = run_single(enc_dp(OP_MOV, rd=15, rm=14), regs, 0x00000080)
    check_eq(out["regs"][15], 0x00008004, "MOV PC,LR with bit0 -> ARM")

    # MOV PC, LR with bit1 set: (result & ~3) + 4
    regs[14] = 0x00008002
    blk, out = run_single(enc_dp(OP_MOV, rd=15, rm=14), regs, 0x00000080)
    check_eq(out["regs"][15], 0x00008004, "MOV PC,LR misaligned ARM")
    regs[14] = 0x00008007
    blk, out = run_single(enc_dp(OP_MOV, rd=15, rm=14), regs, 0x00000080)
    check_eq(out["regs"][15], 0x00008008, "MOV PC,LR bit0/1 set ARM")

    # MOVEQ PC, LR: Z clear -> fall through; Z set -> taken
    regs = [0] * 16
    regs[14] = 0x00009000
    regs[15] = addr + 4
    word = enc_dp(OP_MOV, rd=15, rm=14, cond=0x0)
    blk, out = run_single(word, regs, 0x00000080)  # Z=0
    check_eq(out["regs"][15], addr + 8, "MOVEQ not taken falls through")
    blk, out = run_single(word, regs, 0x40000080)  # Z=1
    check_eq(out["regs"][15], 0x00009004, "MOVEQ taken branches")
    check_eq(blk["instrs"], 1, "MOVEQ instr count")

    # ADD PC, R1, R2 (no flags) -> PC = (R1+R2) & ~3 + 4
    regs = [0] * 16
    regs[1] = 0x1000
    regs[2] = 0x234
    word = enc_dp(OP_ADD, rd=15, rn=1, rm=2)
    blk, out = run_single(enc_dp(OP_MOV, rd=5, rm=5) if False else word, regs, 0x00000080)
    check_eq(out["regs"][15], 0x1238, "ADD PC,R1,R2 -> (0x1234)+4")

    # ADDS PC, R1, R2 is rejected (S=1 PC writes restore CPSR).
    blk = compile_block([enc_dp(OP_ADD, rd=15, rn=1, rm=2, S=1)], addr=addr)
    check(not blk["ok"], "ADDS PC rejected")

    # MOV PC, R1, LSL #1 (shifted PC write uses the shifter)
    regs = [0] * 16
    regs[1] = 0x800
    word = enc_dp_shift(OP_MOV, rd=15, rn=0, rm=1, shift_type=SHIFT_LSL, amount=1)
    blk, out = run_single(word, regs, 0x00000080)
    check_eq(out["regs"][15], 0x1004, "MOV PC, R1, LSL #1")


@test
def test_arm_mrs_msr_differential():
    """MRS/MSR (CPSR flags only) match Unicorn ARM."""
    rng = random.Random(0x6A117008)
    total = 0
    addr = 0x1000
    for _ in range(40):
        rd = rng.randrange(0, 13)
        regs = [rand_val(rng) for _ in range(16)]
        nzcv = rng.randrange(16)
        word = enc_mrs(rd, spsr=False)
        regs[15] = addr + 4
        init = (nzcv << 28) | 0x80
        blk, out = run_single(word, regs, init)
        ref_regs, ref_cpsr = ref_arm.run(word, regs, nzcv << 28)
        # Unicorn sets the flags region to nzcv; non-flag low bits differ in
        # mode/T encoding, so compare flags and the loaded register.
        check_eq(out["regs"][rd] >> 28, ref_regs[rd] >> 28, "MRS flags read")
        check_eq(out["regs"][rd] & 0x0FFFFFFF, init & 0x0FFFFFFF, "MRS full CPSR")
        check_eq(out["cpsr"], init, "MRS leaves CPSR unchanged")
        total += 1
    # MSR CPSR_f / _fx / _fs with immediate and register operands.
    for _ in range(40):
        field_mask = rng.choice([0x8, 0xC, 0xA, 0xE, 0x4, 0x2])
        nzcv = rng.randrange(16)
        init = (nzcv << 28) | 0x80
        if rng.random() < 0.5:
            imm8 = rng.randrange(256)
            rot = rng.randrange(16)
            word = enc_msr_imm(imm8, rot, field_mask)
            regs = [0] * 15 + [addr + 4]
            # Unicorn accepts MSR immediate; differential on flags.
            blk, out = run_single(word, regs, init)
            ref_regs, ref_cpsr = ref_arm.run(word, regs, nzcv << 28)
            check_eq(flags_of(out["cpsr"]), flags_of(ref_cpsr),
                     f"MSR imm flags mask={field_mask:#x} word={word:#010x}")
            check_eq(out["regs"][15], addr + 8, "MSR imm fallthrough")
        else:
            rm = rng.randrange(0, 13)
            regs = [rand_val(rng) for _ in range(15)] + [addr + 4]
            word = enc_msr_reg(rm, field_mask)
            blk, out = run_single(word, regs, init)
            ref_regs, ref_cpsr = ref_arm.run(word, regs, nzcv << 28)
            check_eq(flags_of(out["cpsr"]), flags_of(ref_cpsr),
                     f"MSR reg flags mask={field_mask:#x} word={word:#010x}")
        total += 1
    # Mode byte must be preserved (control field never written).
    out = run_single(enc_msr_imm(0xFF, 0, 0x8), [0] * 15 + [addr + 4], 0x0000001F)[1]
    check_eq(out["cpsr"] & 0x1F, 0x1F, "MSR flags keeps mode")
    print(f"    [ARM MRS/MSR differential: {total} cases]")


@test
def test_arm_special_helper_svc_and_cp15():
    """SVC / MRC / MCR go through the special helper with the right ABI and
    mirror melonDS's interpreter state transitions (modeled)."""
    addr = 0x1000
    H.special.reset()
    # ARM SVC #0x11
    word = enc_swi(0x11)
    regs = [0x1234] * 15 + [addr + 4]
    regs[13] = 0x7000
    blk, out = run_single(word, regs, 0x00000080)
    check_eq(blk["instrs"], 1, "SVC instr count")
    check(len(H.special.calls) == 1, "SVC called special helper once")
    check_eq(H.special.calls[0][0], SPEC_SVC, "SVC op")
    check_eq(H.special.calls[0][1], word, "SVC raw")
    check_eq(H.special.calls[0][2], addr, "SVC pc address")
    check_eq(out["cpsr"], (0x00000080 & ~0xBF) | 0x93, "SVC CPSR mode")
    check_eq(out["regs"][14], addr + 4, "SVC LR = pcAddr + 4 (ARM)")
    check_eq(out["regs"][15], EXC_BASE + 0x08 + 4, "SVC R15 vector")

    # Thumb SWI #5 via the same helper
    H.special.reset()
    hw = t_swi(5)
    regs[15] = addr + 2
    blk, out = run_single(hw, regs, 0x000000A0, thumb=True)
    check_eq(blk["instrs"], 1, "Thumb SWI instr count")
    check_eq(H.special.calls[0][0], SPEC_SVC, "Thumb SWI op")
    check_eq(H.special.calls[0][2], addr, "Thumb SWI pc")
    check_eq(out["regs"][14], addr + 2, "Thumb SWI LR = pcAddr + 2")
    check_eq(out["cpsr"], ((0x000000A0 & ~0xBF) | 0x93) & ~0x20, "Thumb SWI CPSR clears T")
    check_eq(out["regs"][15], EXC_BASE + 0x08 + 4, "Thumb SWI R15 vector")

    # MRC p15, 0, r3, c1, c0, 0 -> model CP15 read value
    H.special.reset()
    word = enc_cp("mrc", 15, 1, 0, rt=3, opc1=0, opc2=0)
    regs = [0] * 15 + [addr + 4]
    regs[3] = 0xDEAD0000
    blk, out = run_single(word, regs, 0x00000080)
    check_eq(H.special.calls[0][0], SPEC_MRC, "MRC op")
    check_eq(H.special.calls[0][1], word, "MRC raw")
    check_eq(out["regs"][3], 0xC0DE0000 | ((1 << 8) & 0xFFFF), "MRC CP15 model read")
    check_eq(out["regs"][15], addr + 8, "MRC fallthrough")

    # MCR p15, 0, r2, c7, c10, 4 (drain write buffer) -> model write recorded
    H.special.reset()
    word = enc_cp("mcr", 15, 7, 10, rt=2, opc1=0, opc2=4)
    regs = [0] * 15 + [addr + 4]
    regs[2] = 0x44444444
    blk, out = run_single(word, regs, 0x00000080)
    check_eq(H.special.calls[0][0], SPEC_MCR, "MCR op")
    check_eq(H.special.cp15_writes, [((7 << 8) | (10 << 4) | 4, 0x44444444)], "MCR CP15 write")

    # Predicated MRC: condition false -> helper not called.
    H.special.reset()
    word = enc_cp("mrc", 15, 1, 0, rt=3, cond=0x0)  # MRCEQ
    regs = [0] * 15 + [addr + 4]
    regs[3] = 0x1111
    blk, out = run_single(word, regs, 0x00000080)  # Z=0 -> skipped
    check_eq(H.special.calls, [], "predicated-off MRC skips helper")
    check_eq(out["regs"][3], 0x1111, "predicated-off MRC keeps Rt")

    # Unsupported coprocessor number -> model executes the undefined exception.
    H.special.reset()
    word = enc_cp("mrc", 7, 0, 0, rt=1)
    regs = [0] * 15 + [addr + 4]
    blk, out = run_single(word, regs, 0x00000080)
    check_eq(out["regs"][14], addr + 4, "undefined MRC sets LR = pcAddr + 4 (ARM)")
    check_eq(out["regs"][15], EXC_BASE + 0x04 + 4, "undefined MRC vector")

    # MSR control-field writes are rejected at compile time.
    check(not compile_block([enc_msr_imm(0xD3, 0, 0x1)], addr=addr)["ok"], "MSR control rejected")
    check(compile_block([enc_msr_imm(0xF0000000, 0, 0x8)], addr=addr)["ok"], "MSR flags accepted")
    print("    [ARM SVC/CP15 special-helper ABI verified]")


@test
def test_thumb_shift_differential():
    rng = random.Random(0x6A117009)
    total = 0
    # Format 1: LSL/LSR/ASR immediate (all 32 amounts on edge inputs)
    for kind in (0, 1, 2):
        for imm5 in range(32):
            for _ in range(2):
                rd = rng.randrange(8)
                rm = rng.randrange(8)
                hw = t_fmt1(kind, rd, rm, imm5)
                regs = [rand_val(rng) for _ in range(15)]
                nzcv = rng.randrange(16)
                thumb_single_diff(hw, regs, nzcv)
                total += 1
    # Format 4: register shifts LSL/LSR/ASR/ROR (ALU opcodes 2,3,4,7)
    for alu in (2, 3, 4, 7):
        for amount in (0, 1, 2, 7, 16, 31, 32, 33, 63, 64, 255):
            for _ in range(2):
                rd = rng.randrange(8)
                rm = rng.randrange(8)
                hw = t_fmt4(alu, rd, rm)
                regs = [rand_val(rng) for _ in range(15)]
                regs[rm] = amount | (rng.getrandbits(16) << 8)
                nzcv = rng.randrange(16)
                thumb_single_diff(hw, regs, nzcv)
                total += 1
    # NEG (alu 9) and MUL (alu 0xD)
    for alu in (9, 0xD):
        for _ in range(24):
            rd, rm = rng.randrange(8), rng.randrange(8)
            hw = t_fmt4(alu, rd, rm)
            regs = [rand_val(rng) for _ in range(15)]
            nzcv = rng.randrange(16)
            thumb_single_diff(hw, regs, nzcv)
            total += 1
    # Thumb MUL C model: ARM9 preserves, ARM7 clears.
    addr = 0x1000
    hw = t_fmt4(0xD, 0, 1)
    regs = [7, 3] + [0] * 13 + [addr + 2]
    out = run_single(hw, regs, 0x200000A0, thumb=True, cpu=0)[1]
    check_eq(flags_of(out["cpsr"]), 0x2, "Thumb MUL ARM9 preserves C")
    out = run_single(hw, regs, 0x200000A0, thumb=True, cpu=1)[1]
    check_eq(flags_of(out["cpsr"]), 0x0, "Thumb MUL ARM7 clears C")
    print(f"    [Thumb shift/NEG/MUL differential: {total} cases]")


@test
def test_thumb_adr_sp_and_hiregs_differential():
    rng = random.Random(0x6A11700A)
    total = 0
    addr = 0x1000
    # Format 12: ADD Rd, SP, #imm matches Unicorn; ADR is PC-relative, so it is
    # compared against melonDS's T_ADD_PCREL formula ((PC & ~2) + imm8*4) with
    # the block address used as PC.
    for sp in (False, True):
        for imm8 in (0, 1, 7, 0x7F, 0xFF):
            for _ in range(2):
                rd = rng.randrange(8)
                hw = t_fmt12(sp, rd, imm8)
                regs = [rand_val(rng) for _ in range(15)]
                regs[13] = rng.getrandbits(32)
                nzcv = rng.randrange(16)
                if sp:
                    thumb_single_diff(hw, regs, nzcv)
                else:
                    regs16 = list(regs) + [addr + 2]
                    blk, out = run_single(hw, regs16, (nzcv << 28) | 0x20 | 0x80, thumb=True)
                    check_eq(out["regs"][rd], ((addr + 4) & ~3) + imm8 * 4, "Thumb ADR")
                    check_eq(out["cpsr"], (nzcv << 28) | 0x20 | 0x80, "Thumb ADR flags untouched")
                total += 1
    # Format 5 high-register ADD / CMP / MOV (no PC)
    for op in (0, 1, 2):
        for _ in range(24):
            while True:
                rd, rm = rng.randrange(0, 15), rng.randrange(0, 15)
                if rd >= 8 or rm >= 8:
                    break
            hw = t_fmt5(op, rd, rm)
            regs = [rand_val(rng) for _ in range(15)]
            nzcv = rng.randrange(16)
            thumb_single_diff(hw, regs, nzcv)
            total += 1
    # CMP with Rd == PC: the PC operand is the pipeline value addr + 4
    # (Unicorn's reference executes at its own REF_BASE, so compare against
    # melonDS's T_CMP_HIREG formula explicitly).
    for rm in (0, 3, 8, 9):
        hw = t_fmt5(1, 15, rm)
        regs = [rand_val(rng) for _ in range(16)]
        regs[15] = addr + 2
        nzcv = rng.randrange(16)
        init = (nzcv << 28) | 0x20 | 0x80
        blk, out = run_single(hw, regs, init, thumb=True)
        a = (addr + 4) & 0xFFFFFFFF
        b = regs[rm] & 0xFFFFFFFF
        res = (a - b) & 0xFFFFFFFF
        n = 1 if (res >> 31) else 0
        z = 1 if res == 0 else 0
        c = 1 if a >= b else 0
        v = 1 if (((a ^ b) & 0x80000000) and ((a ^ res) & 0x80000000)) else 0
        check_eq(flags_of(out["cpsr"]), (n << 3) | (z << 2) | (c << 1) | v, "CMP PC, Rm flags")
        check_eq(out["regs"][15], addr + 4, "CMP PC fallthrough")
        total += 1
    print(f"    [Thumb ADR/SP/hi-register differential: {total} cases]")


@test
def test_thumb_pop_pc_and_push_lr():
    addr = 0x1000
    # PUSH {r4, lr}
    hw = t_push(0x10, lr=True)
    regs = [0] * 16
    regs[4] = 0x44444444
    regs[14] = 0xEEEEEEEE
    regs[13] = 0x7000
    regs[15] = addr + 2
    H.memory.clear()
    blk, out = run_single(hw, regs, 0x000000A0, thumb=True)
    check_eq(blk["memops"], 2, "PUSH LR memops")
    check_eq(H._read_mem(0x6FF8, 4), 0x44444444, "PUSH stored r4")
    check_eq(H._read_mem(0x6FFC, 4), 0xEEEEEEEE, "PUSH stored lr")
    check_eq(out["regs"][13], 0x6FF8, "PUSH SP")
    check_eq([c[0] for c in H.calls], [WRITE32, WRITE32S], "PUSH bus ops")

    # POP {r4, pc}: ARM9 interworks based on bit0 of the popped value.
    H.memory.clear()
    H._write_mem(0x7000, 0x44444444, 4)
    H._write_mem(0x7004, 0x00008001, 4)  # Thumb target
    hw = t_pop(0x10, pc=True)
    regs = [0] * 16
    regs[13] = 0x7000
    regs[15] = addr + 2
    blk, out = run_single(hw, regs, 0x000000A0, thumb=True, cpu=0)
    check_eq(blk["memops"], 2, "POP PC memops")
    check_eq([c[0] for c in H.calls], [READ32, READ32S], "POP PC bus ops")
    check_eq(out["regs"][4], 0x44444444, "POP PC loaded r4")
    check_eq(out["regs"][13], 0x7008, "POP PC SP")
    check_eq(out["regs"][15], 0x00008002, "POP PC thumb target")
    check_eq(out["cpsr"] & 0x20, 0x20, "POP PC T set")

    # Same pop with an ARM target (bit0 clear) on ARM9 -> interworks to ARM.
    H.memory.clear()
    H._write_mem(0x7000, 0x44444444, 4)
    H._write_mem(0x7004, 0x00008000, 4)
    blk, out = run_single(hw, regs, 0x000000A0, thumb=True, cpu=0)
    check_eq(out["regs"][15], 0x00008004, "POP PC ARM target + 4")
    check_eq(out["cpsr"] & 0x20, 0, "POP PC ARM target clears T")

    # ARM7: pc |= 1, always stays Thumb even when bit0 is clear.
    H.memory.clear()
    H._write_mem(0x7000, 0x44444444, 4)
    H._write_mem(0x7004, 0x00008000, 4)
    blk, out = run_single(hw, regs, 0x000000A0, thumb=True, cpu=1)
    check_eq(out["regs"][15], 0x00008002, "ARM7 POP PC forces Thumb")
    check_eq(out["cpsr"] & 0x20, 0x20, "ARM7 POP PC T set")

    # POP {pc} with a single entry (no low registers, ordinal 0 -> non-seq read).
    H.memory.clear()
    H._write_mem(0x7000, 0x00009001, 4)
    regs = [0] * 16
    regs[13] = 0x7000
    regs[15] = addr + 2
    hw = t_pop(0x00, pc=True)
    blk, out = run_single(hw, regs, 0x000000A0, thumb=True, cpu=0)
    check_eq(blk["memops"], 1, "POP {pc} memops")
    check_eq([c[0] for c in H.calls], [READ32], "POP {pc} bus ops")
    check_eq(out["regs"][15], 0x00009002, "POP {pc} target")
    check_eq(out["regs"][13], 0x7004, "POP {pc} SP")
    print("    [Thumb PUSH/POP with LR/PC verified]")


@test
def test_thumb_bl_blx_pairs():
    addr = 0x1000
    # Forward BL +0x40: LR = addr + 5, target thumb = addr + 4 + 0x40 = 0x1044
    words = t_bl_pair(0x40, bl=True)
    regs = [0] * 16
    regs[15] = addr + 2
    blk = compile_block(words, thumb=True, addr=addr)
    assert blk["ok"], "BL pair supported"
    check_eq(blk["bytes"], 4, "BL pair bytes")
    check_eq(blk["instrs"], 1, "BL pair instr count")
    out = H.run(blk["host"], regs, 0x000000A0)
    check_eq(out["regs"][14], addr + 5, "BL LR")
    check_eq(out["regs"][15], 0x1044 + 2, "BL target R15")
    check_eq(out["cpsr"] & 0x20, 0x20, "BL stays Thumb")

    # Backward BL (negative delta)
    words = t_bl_pair(-0x200, bl=True)
    out = H.run(compile_block(words, thumb=True, addr=addr)["host"], regs, 0x000000A0)
    check_eq(out["regs"][15], (addr + 4 - 0x200) + 2, "BL backward target")
    check_eq(out["regs"][14], addr + 5, "BL backward LR")

    # BLX on ARM9: switches to ARM (target aligned down + 4, T cleared).
    words = t_bl_pair(0x31, bl=False)  # target = 0x1004 + 0x31 = 0x1035 -> &~3 = 0x1034
    blk = compile_block(words, thumb=True, addr=addr, cpu=0)
    check(blk["ok"], "BLX pair ARM9 supported")
    out = H.run(blk["host"], regs, 0x000000A0)
    check_eq(out["regs"][14], addr + 5, "BLX LR keeps thumb bit")
    check_eq(out["regs"][15], (0x1035 & ~3) + 4, "BLX ARM target")
    check_eq(out["cpsr"] & 0x20, 0, "BLX clears T")

    # ARM7 executes the BLX pair as BL (stays Thumb).
    out = H.run(compile_block(words, thumb=True, addr=addr, cpu=1)["host"], regs, 0x000000A0)
    check_eq(out["regs"][15], (0x1035 & ~1) + 2, "ARM7 BLX-as-BL target")
    check_eq(out["cpsr"] & 0x20, 0x20, "ARM7 BLX-as-BL stays Thumb")

    # BLX pair with odd immediate bit0 is undefined on ARM9 -> rejected.
    words = [0xF000, 0xE801]
    check(not compile_block(words, thumb=True, addr=addr, cpu=0)["ok"], "odd BLX rejected ARM9")
    # ... but executed as BL on ARM7.
    check(compile_block(words, thumb=True, addr=addr, cpu=1)["ok"], "ARM7 BLX odd accepted")

    # Thumb-2 32-bit encodings still reject the whole block.
    check(not compile_block([0xF000, 0x0000], thumb=True, addr=addr)["ok"], "Thumb-2 reject")
    check(not compile_block([0xE800, 0x0000], thumb=True, addr=addr)["ok"], "11101 prefix reject")
    # BL pair inside a block after an instruction: both count, pair terminates.
    words = [t_fmt3(0, 0, 5)] + t_bl_pair(0x20, bl=True)
    blk = compile_block(words, thumb=True, addr=addr)
    assert blk["ok"]
    check_eq(blk["instrs"], 2, "ALU + BL pair instrs")
    check_eq(blk["bytes"], 6, "ALU + BL pair bytes")
    out = H.run(blk["host"], regs, 0x000000A0)
    check_eq(out["regs"][0], 5, "ALU before BL")
    check_eq(out["regs"][14], (addr + 2) + 4 + 1, "BL pair LR after ALU")
    check_eq(out["regs"][15], (addr + 2) + 4 + 0x20 + 2, "BL pair target after ALU")
    print("    [Thumb BL/BLX pair verified]")


@test
def test_thumb_hi_pc_writes_and_bx_blx():
    addr = 0x1000
    # MOV PC, R1 -> Target = R1 | 1 (forced Thumb)
    hw = t_fmt5(2, 15, 1)
    regs = [0] * 16
    regs[1] = 0x3000
    regs[15] = addr + 2
    out = run_single(hw, regs, 0x000000A0, thumb=True)[1]
    check_eq(out["regs"][15], 0x3002, "MOV PC,R1 forced Thumb")
    check_eq(out["cpsr"] & 0x20, 0x20, "MOV PC T set")
    regs[1] = 0x3001
    out = run_single(hw, regs, 0x000000A0, thumb=True)[1]
    check_eq(out["regs"][15], 0x3002, "MOV PC,R1 with bit0")

    # ADD PC, R1 -> ((addr + 4) + R1) | 1 forced Thumb
    hw = t_fmt5(0, 15, 1)
    regs[1] = 0x100
    out = run_single(hw, regs, 0x000000A0, thumb=True)[1]
    check_eq(out["regs"][15], ((addr + 4 + 0x100) & ~1) + 2, "ADD PC,R1")

    # BX R3 interworking (both states) - same as before but through the refactored path
    regs = [0] * 16
    regs[15] = addr + 2
    hw = t_bx(3)
    regs[3] = 0x4000
    out = run_single(hw, regs, 0x000000A0, thumb=True)[1]
    check_eq(out["regs"][15], 0x4004, "BX -> ARM")
    check_eq(out["cpsr"] & 0x20, 0, "BX -> ARM T clear")
    regs[3] = 0x4001
    out = run_single(hw, regs, 0x000000A0, thumb=True)[1]
    check_eq(out["regs"][15], 0x4002, "BX -> Thumb")
    check_eq(out["cpsr"] & 0x20, 0x20, "BX -> Thumb T set")

    # BLX R3: LR = addr + 3 (Thumb return), interworking target
    regs[3] = 0x5000
    hw = t_bx(3, link=True)
    blk = compile_block([hw], thumb=True, addr=addr, cpu=0)
    assert blk["ok"], "Thumb BLX Rm supported on ARM9"
    out = H.run(blk["host"], regs, 0x000000A0)
    check_eq(out["regs"][14], addr + 3, "Thumb BLX LR")
    check_eq(out["regs"][15], 0x5004, "Thumb BLX ARM target")
    check_eq(out["cpsr"] & 0x20, 0, "Thumb BLX clears T")
    # ARM7 rejects Thumb BLX Rm (core has no Thumb BLX).
    check(not compile_block([hw], thumb=True, addr=addr, cpu=1)["ok"], "ARM7 rejects BLX Rm")

    # Unconditional B still works through the refactored terminator.
    hw = 0xE000 | (((0x40) >> 1) & 0x7FF)
    out = run_single(hw, regs, 0x000000A0, thumb=True)[1]
    check_eq(out["regs"][15], addr + 4 + 0x40 + 2, "Thumb B target")
    print("    [Thumb hi-register PC writes / BX / BLX Rm verified]")


@test
def test_phase6_rejections():
    addr = 0x1000
    arm_bad = {
        "CDP": 0xEE000000,
        "LDC": 0xED900000,
        "BLX_imm": 0xFA000001,
        "ARM_LDM_PC": 0xE8BD8010,
        "MUL_Rd15": enc_mul(15, 1, 2),
        "MUL_Rm15": enc_mul(0, 15, 2),
        "MLA_Rn15": enc_mla(0, 1, 2, 15),
        "UMULL_same": enc_mull(4, 1, 1, 2, 3),
        "UMULL_hi15": enc_mull(4, 15, 0, 2, 3),
        "SMULL_lo15": enc_mull(6, 0, 15, 2, 3),
        "MRS_pc": enc_mrs(15),
        "MSR_control_imm": enc_msr_imm(0xD3, 0, 0x1),
        "MSR_control_reg": enc_msr_reg(0, 0x1),
        "MRC_pc": enc_cp("mrc", 15, 1, 0, rt=15),
        "MCR_pc": enc_cp("mcr", 15, 1, 0, rt=15),
        "SVC_cond": enc_swi(1, cond=0x1),
        "BX_cond": enc_bx(3, cond=0x0),
        "DP_rn_pc": enc_dp(OP_ADD, rd=0, rn=15, rm=1),
        "DP_rm_pc": enc_dp(OP_ADD, rd=0, rn=1, rm=15),
        "DP_shift_rm_pc": enc_dp_shift(OP_ADD, 0, 1, 15, SHIFT_LSL, 1),
        "DP_shift_rs_pc": enc_dp_shift(OP_ADD, 0, 1, 2, SHIFT_LSL, rs=15),
        "MOVS_pc": enc_dp(OP_MOV, rd=15, rm=1, S=1),
        "SWP": 0xE1000090,
        "LDRD": 0xE1C100D0,
    }
    for name, word in arm_bad.items():
        blk = compile_block([word], addr=addr)
        assert not blk["ok"], f"ARM {name} ({word:#010x}) should be rejected"
        assert blk["host"] == b"" and blk["bytes"] == 0 and blk["instrs"] == 0

    # Whole-block rejection when a later instruction is unsupported.
    good = enc_dp(OP_ADD, rd=0, rn=1, rm=2)
    for tail in (0xEE000000, enc_swi(1, cond=0x1), enc_cp("mrc", 15, 1, 0, rt=15)):
        blk = compile_block([good, tail], addr=addr)
        check(not blk["ok"], "block with unsupported tail rejected")
        check(blk["bytes"] == 0 and blk["instrs"] == 0, "rejected block reports zero metadata")

    thumb_bad = {
        "UDF": 0xDE00,
        "LDM_base": 0xC801,
        "STM_base": 0xC001,
        "POP_empty": 0xBC00,
        "PUSH_empty": 0xB400,
        "BX_PC": t_bx(15),
        "LDRSB_reg": 0x5680,
        "LDRSH_reg": 0x5E80,
        "ADD_low_low": t_fmt5(0, 0, 1),
        "MOV_rm_pc": t_fmt5(2, 0, 15),
        "thumb2_11101": 0xE800,
        "thumb2_pair": None,
    }
    for name, hw in thumb_bad.items():
        if hw is None:
            blk = compile_block([0xF000, 0x0000], thumb=True, addr=addr)
        else:
            blk = compile_block([hw], thumb=True, addr=addr)
        assert not blk["ok"], f"Thumb {name} should be rejected"
        assert blk["host"] == b"" and blk["bytes"] == 0 and blk["instrs"] == 0
    print("    [Phase 6 rejection matrix verified]")


@test
def test_mixed_blocks():
    # ARM: CMP r0, r1 ; ADDEQ r2, r2, r3, LSL #1 ; MOV PC, LR (conditional ALU + shift + PC)
    addr = 0x1000
    words = [
        enc_dp(OP_CMP, rn=0, rm=1, S=1),
        enc_dp_shift(OP_ADD, rd=2, rn=2, rm=3, shift_type=SHIFT_LSL, amount=1, S=0, cond=0x0),
        enc_dp(OP_MOV, rd=15, rm=14),
    ]
    regs = [0] * 16
    regs[0], regs[1] = 5, 5
    regs[2], regs[3] = 10, 0x80000001
    regs[14] = 0x0000A000
    regs[15] = addr + 4
    blk = compile_block(words, addr=addr)
    assert blk["ok"], "mixed ARM block supported"
    check_eq(blk["instrs"], 3, "mixed ARM instrs")
    out = H.run(blk["host"], regs, 0x00000080)
    check_eq(out["regs"][2], (10 + 2) & 0xFFFFFFFF, "ADDEQ executed (Z=1)")
    check_eq(out["regs"][15], 0xA004, "MOV PC,LR target")
    check_eq(H.shift_calls, 1, "shift helper called once")
    # Z clear: ADDEQ skipped, flags from CMP preserved in CPSR at exit.
    regs[0] = 4
    out = H.run(blk["host"], regs, 0x00000080)
    check_eq(out["regs"][2], 10, "ADDEQ skipped when Z=0")
    check_eq(flags_of(out["cpsr"]), 0x8, "CMP flags preserved on exit")

    # Thumb: LSLS r0, r1, #2 ; ADDS r0, #1 ; PUSH {r0, lr} ; POP {r0, pc}
    taddr = 0x2000
    thw = [t_fmt1(0, 0, 1, 2), t_fmt3(2, 0, 1), t_push(0x01, lr=True), t_pop(0x01, pc=True)]
    H.memory.clear()
    H._write_mem(0x6000, 0x00001001, 4)  # return target + 0x... wait stack grows down
    regs = [0] * 16
    regs[1] = 0x40000001
    regs[13] = 0x7000
    regs[14] = 0x00002005
    regs[15] = taddr + 2
    # Block terminates at PUSH (Push is not a terminator, POP PC is); so compile
    # first three and check, then POP separately.
    blk = compile_block(thw[:3], thumb=True, addr=taddr)
    assert blk["ok"], "thumb mixed block"
    check_eq(blk["instrs"], 3, "thumb mixed instrs")
    out = H.run(blk["host"], regs, 0x000000A0)
    check_eq(out["regs"][0], ((0x40000001 << 2) & 0xFFFFFFFF) + 1, "thumb LSL+ADD")
    check_eq(out["regs"][13], 0x6FF8, "thumb PUSH sp")
    # Now POP {r0, pc} from the pushed frame: r0=0x...04, pc=lr=0x2005
    blk2 = compile_block([t_pop(0x01, pc=True)], thumb=True, addr=taddr + 6)
    out = H.run(blk2["host"], out["regs"], 0x000000A0)
    check_eq(out["regs"][0], ((0x40000001 << 2) & 0xFFFFFFFF) + 1, "POP restored r0")
    check_eq(out["regs"][15], 0x00002006, "POP pc -> thumb target")
    check_eq(out["regs"][13], 0x7000, "POP sp restored")
    print("    [mixed ARM/Thumb blocks verified]")


def main():
    for fn in TESTS:
        name = fn.__name__
        try:
            fn()
            COUNTS["passed"] += 1
            print(f"PASS {name}")
        except Exception as ex:
            COUNTS["failed"] += 1
            FAILURES.append((name, str(ex)))
            print(f"FAIL {name}: {ex}")
    print("-" * 60)
    print(f"Tests: {COUNTS['passed']} passed, {COUNTS['failed']} failed; "
          f"AArch64 block runs: {H.run_count}")
    if FAILURES:
        print("FAILURES:")
        for name, msg in FAILURES:
            print(f"  - {name}: {msg}")
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
