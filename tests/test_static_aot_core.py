#!/usr/bin/env python3
"""Unicorn verification harness for StaticAotCodegen (ARM + Thumb-1 conservative subset).

Compiles guest blocks through the real C++ codegen (aotlib.dll), executes the
emitted AArch64 machine code on Unicorn AArch64, and checks R/CPSR/R15/InstrCount.
ALU semantics are additionally differential-tested against Unicorn's ARM core
running the original ARM/Thumb instructions.
"""
import ctypes
import os
import random
import struct
import subprocess
import sys
from pathlib import Path

from unicorn import *
from unicorn.arm64_const import *
from unicorn.arm_const import *

ROOT = Path(__file__).resolve().parents[1]
CPP = ROOT / "android/app/src/main/cpp"
DLL = Path(os.environ.get("TMPDIR", "E:/Hermes/profiles/coder/cache/scratch")) / "flip_static_aot_core_test.dll"

subprocess.run([
    "g++", "-std=c++17", "-shared", "-static", "-O2", "-I", str(CPP),
    str(ROOT / "tests/static_aot_bridge.cpp"),
    str(CPP / "StaticAot/ArmDecode.cpp"),
    str(CPP / "StaticAot/AArch64Emitter.cpp"),
    str(CPP / "StaticAot/StaticAotCodegen.cpp"),
    "-o", str(DLL),
], check=True)

lib = ctypes.CDLL(str(DLL))
u32p = ctypes.POINTER(ctypes.c_uint32)
for fn_name in ("aot_compile_arm", "aot_compile_thumb"):
    fn = getattr(lib, fn_name)
    fn.restype = ctypes.c_int
    fn.argtypes = [ctypes.c_char_p, ctypes.c_uint32, ctypes.c_uint32, ctypes.c_char_p,
                   ctypes.c_uint32, u32p, u32p, u32p]

CODE_BASE = 0x100000
STATE_BASE = 0x200000
HELPER_BASE = 0x300000
SENTINEL = 0x120000
STATE_SIZE = 128
MEMHELPER_ADDR = HELPER_BASE
SHIFTHELPER_ADDR = HELPER_BASE + 4
SPECIALHELPER_ADDR = HELPER_BASE + 8
CYCLEHELPER_ADDR = HELPER_BASE + 12
SPEC_JUMP = 5
CYC_CODE, CYC_INTERNAL, CYC_DATALOAD, CYC_DATASTORE = 0, 1, 2, 3

# ----------------------------------------------------------------------------
# Compilation wrapper
# ----------------------------------------------------------------------------

def compile_block(code: bytes, guest_addr: int, thumb: bool = False, max_bytes: int = None):
    if max_bytes is None:
        max_bytes = len(code)
    out = ctypes.create_string_buffer(1 << 16)
    code_size = ctypes.c_uint32()
    consumed = ctypes.c_uint32()
    instrs = ctypes.c_uint32()
    fn = lib.aot_compile_thumb if thumb else lib.aot_compile_arm
    ok = fn(code, max_bytes, guest_addr, out, 1 << 16,
            ctypes.byref(code_size), ctypes.byref(consumed), ctypes.byref(instrs))
    host = bytes(out.raw[:code_size.value]) if ok == 1 else b""
    return {
        "ok": ok == 1,
        "rc": ok,
        "bytes": consumed.value,
        "instrs": instrs.value,
        "host": host,
    }


# ----------------------------------------------------------------------------
# AArch64 execution of emitted host code
# ----------------------------------------------------------------------------

class A64Runner:
    def __init__(self):
        self.mu = Uc(UC_ARCH_ARM64, UC_MODE_ARM)
        self.mu.mem_map(CODE_BASE, 0x10000)
        self.mu.mem_map(STATE_BASE, 0x1000)
        self.mu.mem_map(HELPER_BASE, 0x1000)
        self.mu.mem_map(SENTINEL, 0x1000)
        self.mu.mem_write(SENTINEL, struct.pack("<I", 0xD65F03C0))  # RET
        self.mu.mem_write(HELPER_BASE, struct.pack("<IIII", 0xD65F03C0, 0xD65F03C0,
                                                   0xD65F03C0, 0xD65F03C0))
        self.mu.hook_add(UC_HOOK_CODE, self._on_sentinel, begin=SENTINEL, end=SENTINEL)
        self.mu.hook_add(UC_HOOK_CODE, self._on_special, begin=SPECIALHELPER_ADDR,
                         end=SPECIALHELPER_ADDR)
        self.mu.hook_add(UC_HOOK_CODE, self._on_cycle, begin=CYCLEHELPER_ADDR,
                         end=CYCLEHELPER_ADDR)
        self.code_cost = 1
        self.run_count = 0

    def _on_sentinel(self, uc, address, size, user_data):
        uc.emu_stop()

    def _return(self, uc, result):
        uc.reg_write(UC_ARM64_REG_X0, result & 0xFFFFFFFF)
        uc.reg_write(UC_ARM64_REG_PC, uc.reg_read(UC_ARM64_REG_X30))

    def _on_special(self, uc, address, size, _):
        op = uc.reg_read(UC_ARM64_REG_X1) & 0xFFFFFFFF
        arg = uc.reg_read(UC_ARM64_REG_X2) & 0xFFFFFFFF
        raw = bytearray(uc.mem_read(STATE_BASE, STATE_SIZE))
        cpsr = struct.unpack_from("<I", raw, 64)[0]
        if op == SPEC_JUMP:
            # Model cpu->JumpTo(target) interworking.
            target = arg & 0xFFFFFFFF
            if target & 1:
                r15 = ((target & ~1) + 2) & 0xFFFFFFFF
                cpsr = (cpsr | 0x20) & 0xFFFFFFFF
            else:
                r15 = ((target & ~3) + 4) & 0xFFFFFFFF
                cpsr = cpsr & ~0x20 & 0xFFFFFFFF
            struct.pack_into("<I", raw, 64, cpsr)
            struct.pack_into("<I", raw, 60, r15)
            struct.pack_into("<I", raw, 120, 0)
            uc.mem_write(STATE_BASE, bytes(raw))
            self._return(uc, 0)
        else:
            self._return(uc, 0)

    def _on_cycle(self, uc, address, size, _):
        op = uc.reg_read(UC_ARM64_REG_X1) & 0xFFFFFFFF
        a1 = uc.reg_read(UC_ARM64_REG_X2) & 0xFFFFFFFF
        instr_addr = uc.reg_read(UC_ARM64_REG_X4) & 0xFFFFFFFF
        raw = bytearray(uc.mem_read(STATE_BASE, STATE_SIZE))
        cpsr = struct.unpack_from("<I", raw, 64)[0]
        cycles = struct.unpack_from("<i", raw, 68)[0]
        thumb = (cpsr & 0x20) != 0
        cc = 0 if (thumb and (instr_addr & 2)) else self.code_cost
        if op == CYC_CODE:
            add = cc
        elif op == CYC_INTERNAL:
            add = cc + a1
        elif op in (CYC_DATALOAD, CYC_DATASTORE):
            add = max(cc - 6, cc)
        else:
            add = cc
        struct.pack_into("<i", raw, 68, cycles + add)
        struct.pack_into("<I", raw, 72, cc)
        uc.mem_write(STATE_BASE, bytes(raw))
        self._return(uc, 0)

    def run(self, host: bytes, regs, cpsr: int, instr_count: int = 0):
        mu = self.mu
        assert len(host) > 0 and len(host) % 4 == 0
        mu.mem_write(CODE_BASE, host)
        try:
            mu.ctl_remove_cache(CODE_BASE, CODE_BASE + 0x1000)
        except Exception:
            pass
        regs = [(r & 0xFFFFFFFF) for r in regs]
        assert len(regs) == 16
        st = struct.pack("<16I4I5Q2I", *regs, cpsr & 0xFFFFFFFF, 0, 0,
                         instr_count & 0xFFFFFFFF, 0, MEMHELPER_ADDR, SHIFTHELPER_ADDR,
                         SPECIALHELPER_ADDR, CYCLEHELPER_ADDR, 0, 0)
        mu.mem_write(STATE_BASE, st)
        mu.reg_write(UC_ARM64_REG_X0, STATE_BASE)
        mu.reg_write(UC_ARM64_REG_X30, SENTINEL)
        mu.reg_write(UC_ARM64_REG_SP, STATE_BASE + 0x800)
        try:
            mu.emu_start(CODE_BASE, 0)
        except UcError as ex:
            raise RuntimeError(
                f"AArch64 execution failed: {ex} host={host.hex()}") from ex
        self.run_count += 1
        vals = struct.unpack("<16I4I5Q2I", mu.mem_read(STATE_BASE, STATE_SIZE))
        return {
            "regs": list(vals[:16]),
            "cpsr": vals[16],
            "cycles": vals[17],
            "codecycles": vals[18],
            "instrcount": vals[19],
        }


# ----------------------------------------------------------------------------
# Unicorn ARM reference (original ARM / Thumb instruction execution)
# ----------------------------------------------------------------------------

ARM_REGS = [UC_ARM_REG_R0, UC_ARM_REG_R1, UC_ARM_REG_R2, UC_ARM_REG_R3,
            UC_ARM_REG_R4, UC_ARM_REG_R5, UC_ARM_REG_R6, UC_ARM_REG_R7,
            UC_ARM_REG_R8, UC_ARM_REG_R9, UC_ARM_REG_R10, UC_ARM_REG_R11,
            UC_ARM_REG_R12, UC_ARM_REG_R13, UC_ARM_REG_R14]


class ArmRef:
    REF_BASE = 0x40000

    def __init__(self, thumb: bool):
        self.thumb = thumb
        self.mu = Uc(UC_ARCH_ARM, UC_MODE_THUMB if thumb else UC_MODE_ARM)
        self.mu.mem_map(self.REF_BASE, 0x10000)

    def run(self, raw: int, regs, cpsr_flags: int, extra_cpsr: int = 0):
        mu = self.mu
        addr = self.REF_BASE
        if self.thumb:
            mu.mem_write(addr, struct.pack("<H", raw & 0xFFFF))
            until = addr + 2
            begin = addr | 1
            cpsr = (cpsr_flags & 0xF0000000) | 0x20 | 0x13
        else:
            mu.mem_write(addr, struct.pack("<I", raw & 0xFFFFFFFF))
            until = addr + 4
            begin = addr
            cpsr = (cpsr_flags & 0xF0000000) | 0x13
        try:
            mu.ctl_remove_cache(addr, addr + 4)
        except Exception:
            pass
        for i in range(15):
            mu.reg_write(ARM_REGS[i], regs[i] & 0xFFFFFFFF)
        mu.reg_write(UC_ARM_REG_CPSR, cpsr)
        mu.emu_start(begin, until)
        out = [mu.reg_read(ARM_REGS[i]) & 0xFFFFFFFF for i in range(15)]
        ref_cpsr = mu.reg_read(UC_ARM_REG_CPSR) & 0xFFFFFFFF
        out.append(ref_cpsr)  # R15 slot unused; stash cpsr separately below
        out.pop()
        return out, ref_cpsr


# ----------------------------------------------------------------------------
# Encoding helpers
# ----------------------------------------------------------------------------

ARM_OP_AND, ARM_OP_EOR, ARM_OP_SUB, ARM_OP_RSB = 0x0, 0x1, 0x2, 0x3
ARM_OP_ADD, ARM_OP_ADC, ARM_OP_SBC = 0x4, 0x5, 0x6
ARM_OP_TST, ARM_OP_TEQ, ARM_OP_CMP, ARM_OP_CMN = 0x8, 0x9, 0xA, 0xB
ARM_OP_ORR, ARM_OP_MOV, ARM_OP_BIC, ARM_OP_MVN = 0xC, 0xD, 0xE, 0xF

ARM_OP_NAMES = {
    0x0: "AND", 0x1: "EOR", 0x2: "SUB", 0x3: "RSB", 0x4: "ADD", 0x5: "ADC",
    0x6: "SBC", 0x8: "TST", 0x9: "TEQ", 0xA: "CMP", 0xB: "CMN", 0xC: "ORR",
    0xD: "MOV", 0xE: "BIC", 0xF: "MVN",
}
ARM_TEST_OPS = {0x8, 0x9, 0xA, 0xB}
ARM_MOVE_OPS = {0xD, 0xF}


def enc_dp(opcode, rd=0, rn=0, rm=0, imm8=0, rot=0, is_imm=False, S=0, cond=0xE):
    w = (cond << 28) | (int(is_imm) << 25) | (opcode << 21) | (S << 20)
    if opcode not in ARM_MOVE_OPS:
        w |= (rn << 16)
    w |= (rd << 12)
    if is_imm:
        w |= (rot << 8) | (imm8 & 0xFF)
    else:
        w |= rm
    return w & 0xFFFFFFFF


def enc_branch(offset_bytes, link=False, cond=0xE):
    imm24 = (offset_bytes >> 2) & 0xFFFFFF
    return ((cond << 28) | ((0xB if link else 0xA) << 24) | imm24) & 0xFFFFFFFF


def enc_bx(rm, link=False, cond=0xE):
    return ((cond << 28) | 0x012FFF10 | (0x20 if link else 0) | rm) & 0xFFFFFFFF


def thumb_fmt3(op, rd, imm8):
    # op: 0 MOV, 1 CMP, 2 ADD, 3 SUB
    return 0x2000 | (op << 11) | (rd << 8) | (imm8 & 0xFF)


def thumb_fmt2(sub, rd, rn, operand, is_imm):
    return 0x1800 | (int(is_imm) << 10) | (int(sub) << 9) | ((operand & 7) << 6) | \
           ((rn & 7) << 3) | (rd & 7)


def thumb_fmt4(alu, rd, rm):
    return 0x4000 | (alu << 6) | ((rm & 7) << 3) | (rd & 7)


def thumb_fmt5(op, rd, rm):
    # op: 0 ADD, 1 CMP, 2 MOV, 3 (BX/BLX)
    return 0x4400 | (op << 8) | (((rd >> 3) & 1) << 7) | (((rm >> 3) & 1) << 6) | \
           ((rm & 7) << 3) | (rd & 7)


def thumb_bx(rm, link=False):
    return 0x4700 | (0x80 if link else 0) | (((rm >> 3) & 1) << 6) | ((rm & 7) << 3)


def thumb_bcond(cond, offset_bytes):
    imm8 = (offset_bytes >> 1) & 0xFF
    return 0xD000 | ((cond & 0xF) << 8) | imm8


def thumb_b(offset_bytes):
    imm11 = (offset_bytes >> 1) & 0x7FF
    return 0xE000 | imm11


def thumb_sp_add(sub, imm):
    return 0xB000 | (0x80 if sub else 0) | ((imm // 4) & 0x7F)


def put16(words):
    return b"".join(struct.pack("<H", w & 0xFFFF) for w in words)


def put32(words):
    return b"".join(struct.pack("<I", w & 0xFFFFFFFF) for w in words)


def flags_of(cpsr):
    return (cpsr >> 28) & 0xF


def make_regs(rng=None, base=0):
    if rng is None:
        return [0] * 16
    return [rng.getrandbits(32) for _ in range(16)]


# ----------------------------------------------------------------------------
# Test registry
# ----------------------------------------------------------------------------

TESTS = []
FAILURES = []
COUNTS = {"passed": 0, "failed": 0, "a64_runs": 0}


def test(fn):
    TESTS.append(fn)
    return fn


def fail(msg):
    raise AssertionError(msg)


def check_eq(got, exp, what):
    if got != exp:
        fail(f"{what}: got {got:#x} expected {exp:#x}")


a64 = A64Runner()
ref_arm = ArmRef(thumb=False)
ref_thumb = ArmRef(thumb=True)

# ----------------------------------------------------------------------------
# Explicit ARM tests
# ----------------------------------------------------------------------------

@test
def test_arm_fallthrough_and_ic():
    addr = 0x1000
    # MOV R0,#1 (S=0) ; ADD R0,R0,#2 ; SUB R1,R0,#1
    words = [
        enc_dp(ARM_OP_MOV, rd=0, imm8=1, is_imm=True),
        enc_dp(ARM_OP_ADD, rd=0, rn=0, imm8=2, is_imm=True),
        enc_dp(ARM_OP_SUB, rd=1, rn=0, imm8=1, is_imm=True),
    ]
    blk = compile_block(put32(words), addr)
    assert blk["ok"], "block should be supported"
    check_eq(blk["bytes"], 12, "bytesConsumed")
    check_eq(blk["instrs"], 3, "instrCount")
    regs = [0] * 16
    regs[15] = addr + 4
    out = a64.run(blk["host"], regs, 0)
    assert out["regs"][0] == 3 and out["regs"][1] == 2, f"regs {out['regs'][:2]}"
    check_eq(out["regs"][15], addr + 12 + 4, "R15")
    check_eq(out["instrcount"], 3, "InstrCount")
    # Per-instruction cycle accounting: 3 ARM ALU instructions at code cost 1.
    check_eq(out["cycles"], 3, "Cycles accumulated per instruction")
    check_eq(out["codecycles"], 1, "CodeCycles diagnostic last code-side cost")


@test
def test_arm_cap_32_instrs():
    addr = 0x2000
    words = [enc_dp(ARM_OP_MOV, rd=0, rm=0) for _ in range(40)]
    blk = compile_block(put32(words), addr, max_bytes=160)
    assert blk["ok"]
    check_eq(blk["instrs"], 32, "capped instrCount")
    check_eq(blk["bytes"], 128, "capped bytes")
    regs = [0] * 16
    regs[15] = addr + 4
    out = a64.run(blk["host"], regs, 0)
    check_eq(out["regs"][15], addr + 132, "R15 after capped block")
    check_eq(out["instrcount"], 32, "InstrCount capped")


@test
def test_arm_incomplete_and_empty():
    addr = 0x1000
    blk = compile_block(b"", addr)
    assert not blk["ok"] and blk["bytes"] == 0
    blk = compile_block(b"\x00\x00\x00\x00", addr, max_bytes=2)
    assert not blk["ok"], "2 bytes cannot form ARM instruction"
    blk = compile_block(b"\x00", addr, thumb=True)
    assert not blk["ok"], "1 byte Thumb incomplete"
    blk = compile_block(b"\x00\xf0", addr, thumb=True)
    assert not blk["ok"], "truncated 32-bit Thumb pair rejected"
    blk = compile_block(b"", addr, thumb=True)
    assert not blk["ok"]


@test
def test_arm_branch_b_bl():
    addr = 0x1000
    # B +0x20: target = addr + 8 + 0x20
    w = enc_branch(0x20, link=False)
    blk = compile_block(put32([w]), addr)
    assert blk["ok"]
    regs = [0] * 16
    regs[15] = addr + 4
    out = a64.run(blk["host"], regs, 0)
    check_eq(out["regs"][15], addr + 8 + 0x20 + 4, "B R15")
    check_eq(out["regs"][14], 0, "B LR untouched")
    check_eq(out["instrcount"], 1, "B instrCount")

    # BL -0x40 (backward): target = addr + 8 - 0x40
    w = enc_branch(-0x40, link=True)
    blk = compile_block(put32([w]), addr)
    assert blk["ok"]
    out = a64.run(blk["host"], regs, 0)
    check_eq(out["regs"][15], addr + 8 - 0x40 + 4, "BL R15")
    check_eq(out["regs"][14], addr + 4, "BL LR")
    check_eq(out["instrcount"], 1, "BL instrCount")

    # ALU then BL: LR = branch addr + 4, InstrCount = 2
    words = [enc_dp(ARM_OP_MOV, rd=2, imm8=7, is_imm=True), enc_branch(0x100, link=True)]
    blk = compile_block(put32(words), addr)
    assert blk["ok"] and blk["instrs"] == 2
    out = a64.run(blk["host"], regs, 0)
    check_eq(out["regs"][2], 7, "ALU before BL")
    check_eq(out["regs"][14], addr + 4 + 4, "BL LR after ALU")
    branch_addr = addr + 4
    check_eq(out["regs"][15], branch_addr + 8 + 0x100 + 4, "BL target")
    check_eq(out["instrcount"], 2, "InstrCount with BL")


@test
def test_arm_bx_blx():
    addr = 0x1000
    regs = [0] * 16
    regs[15] = addr + 4
    regs[3] = 0x3000

    # BX R3 -> ARM
    blk = compile_block(put32([enc_bx(3)]), addr)
    assert blk["ok"]
    out = a64.run(blk["host"], regs, 0x20)  # T bit set initially should clear
    check_eq(out["regs"][15], 0x3004, "BX->ARM R15")
    assert (out["cpsr"] & 0x20) == 0, "BX->ARM clears T"
    check_eq(out["instrcount"], 1, "BX instrCount")

    # BX R3 with bit0=1 -> Thumb
    regs[3] = 0x3001
    out = a64.run(blk["host"], regs, 0x00000080)
    check_eq(out["regs"][15], 0x3002, "BX->Thumb R15")
    assert (out["cpsr"] & 0x20) != 0, "BX->Thumb sets T"
    assert (out["cpsr"] & 0x80) != 0, "BX preserves other CPSR bits"

    # BX misaligned ARM target (bit1 set): (target & ~3) + 4
    regs[3] = 0x3002
    out = a64.run(blk["host"], regs, 0)
    check_eq(out["regs"][15], 0x3004, "BX misaligned ARM R15")

    # BLX R3 (ARM link, switches to Thumb)
    regs[3] = 0x4001
    blk2 = compile_block(put32([enc_bx(3, link=True)]), addr)
    assert blk2["ok"]
    out = a64.run(blk2["host"], regs, 0)
    check_eq(out["regs"][14], addr + 4, "BLX LR")
    check_eq(out["regs"][15], 0x4002, "BLX R15")
    assert (out["cpsr"] & 0x20) != 0, "BLX sets T"
    check_eq(out["instrcount"], 1, "BLX instrCount")

    # BX LR (R14)
    regs[14] = 0x5000
    blk3 = compile_block(put32([enc_bx(14)]), addr)
    assert blk3["ok"]
    out = a64.run(blk3["host"], regs, 0)
    check_eq(out["regs"][15], 0x5004, "BX LR R15")


def cond_passed(cond, cpsr):
    n = (cpsr >> 31) & 1
    z = (cpsr >> 30) & 1
    c = (cpsr >> 29) & 1
    v = (cpsr >> 28) & 1
    if cond == 0: return z == 1
    if cond == 1: return z == 0
    if cond == 2: return c == 1
    if cond == 3: return c == 0
    if cond == 4: return n == 1
    if cond == 5: return n == 0
    if cond == 6: return v == 1
    if cond == 7: return v == 0
    if cond == 8: return c == 1 and z == 0
    if cond == 9: return not (c == 1 and z == 0)
    if cond == 10: return n == v
    if cond == 11: return n != v
    if cond == 12: return z == 0 and n == v
    if cond == 13: return z == 1 or n != v
    if cond == 14: return True
    return False


@test
def test_arm_conditional_branches_all_flags():
    addr = 0x1000
    regs = [0] * 16
    regs[15] = addr + 4
    for cond in range(15):
        target = addr + 0x48
        w = enc_branch(target - (addr + 8), link=False, cond=cond)
        blk = compile_block(put32([w]), addr)
        assert blk["ok"], f"cond {cond} branch should be supported"
        for nzcv in range(16):
            cpsr = (nzcv << 28) | 0x80
            out = a64.run(blk["host"], regs, cpsr)
            taken = cond_passed(cond, cpsr)
            exp_r15 = (target + 4) if taken else (addr + 8)
            check_eq(out["regs"][15], exp_r15,
                     f"B cond={cond} nzcv={nzcv:04b} taken={taken} R15")
            check_eq(out["cpsr"], cpsr, "branch must not modify CPSR")
            check_eq(out["instrcount"], 1, "branch instrCount")


@test
def test_arm_conditional_bl():
    addr = 0x1000
    regs = [0] * 16
    regs[15] = addr + 4
    regs[14] = 0xCAFEBABE
    target = addr + 0x60
    for cond in (0, 1, 4, 10, 12):
        w = enc_branch(target - (addr + 8), link=True, cond=cond)
        blk = compile_block(put32([w]), addr)
        assert blk["ok"]
        for nzcv in range(16):
            cpsr = nzcv << 28
            out = a64.run(blk["host"], regs, cpsr)
            taken = cond_passed(cond, cpsr)
            check_eq(out["regs"][15], (target + 4) if taken else (addr + 8), "BLcond R15")
            check_eq(out["regs"][14], (addr + 4) if taken else 0xCAFEBABE, "BLcond LR")
            check_eq(out["instrcount"], 1, "BLcond instrCount")


@test
def test_arm_flag_edges():
    addr = 0x1000
    def run(words, regs15, cpsr=0):
        blk = compile_block(put32(words), addr)
        assert blk["ok"], "flag edge block should be supported"
        regs = [0] * 16
        regs[15] = addr + 4
        for r, v in regs15.items():
            regs[r] = v
        return a64.run(blk["host"], regs, cpsr)

    # ADDS 0x7FFFFFFF + 1 -> 0x80000000, N=1 V=1 C=0 Z=0
    out = run([enc_dp(ARM_OP_ADD, rd=0, rn=1, rm=2, S=1)], {1: 0x7FFFFFFF, 2: 1})
    check_eq(out["regs"][0], 0x80000000, "ADDS overflow result")
    check_eq(out["cpsr"] & 0xF0000000, 0x90000000, "ADDS overflow flags")

    # SUBS 0x80000000 - 1 -> 0x7FFFFFFF, N=0 Z=0 C=1 V=1
    out = run([enc_dp(ARM_OP_SUB, rd=0, rn=1, rm=2, S=1)], {1: 0x80000000, 2: 1})
    check_eq(out["regs"][0], 0x7FFFFFFF, "SUBS overflow result")
    check_eq(out["cpsr"] & 0xF0000000, 0x30000000, "SUBS overflow flags")

    # SUBS 3 - 5 -> 0xFFFFFFFE, borrow C=0, N=1
    out = run([enc_dp(ARM_OP_SUB, rd=0, rn=1, rm=2, S=1)], {1: 3, 2: 5})
    check_eq(out["regs"][0], 0xFFFFFFFE, "SUBS borrow result")
    check_eq(out["cpsr"] & 0xF0000000, 0x80000000, "SUBS borrow flags")

    # ADCS 0xFFFFFFFF + 0 + C(1) -> 0, C=1, Z=1
    out = run([enc_dp(ARM_OP_ADC, rd=0, rn=1, rm=2, S=1)],
              {1: 0xFFFFFFFF, 2: 0}, cpsr=0x20000000)
    check_eq(out["regs"][0], 0, "ADCS result")
    check_eq(out["cpsr"] & 0xF0000000, 0x60000000, "ADCS flags")

    # ADCS without carry: 1 + 1 + C(0) -> 2, flags 0
    out = run([enc_dp(ARM_OP_ADC, rd=0, rn=1, rm=2, S=1)], {1: 1, 2: 1}, cpsr=0)
    check_eq(out["regs"][0], 2, "ADCS no carry result")
    check_eq(out["cpsr"] & 0xF0000000, 0, "ADCS no carry flags")

    # SBCS 0 - 0 - !C(1 when C=0) -> 0xFFFFFFFF, N=1, C=0
    out = run([enc_dp(ARM_OP_SBC, rd=0, rn=1, rm=2, S=1)], {1: 0, 2: 0}, cpsr=0)
    check_eq(out["regs"][0], 0xFFFFFFFF, "SBCS result")
    check_eq(out["cpsr"] & 0xF0000000, 0x80000000, "SBCS flags")

    # SBCS 5 - 3 - 0 (C=1) -> 2, C=1
    out = run([enc_dp(ARM_OP_SBC, rd=0, rn=1, rm=2, S=1)],
              {1: 5, 2: 3}, cpsr=0x20000000)
    check_eq(out["regs"][0], 2, "SBCS with C result")
    check_eq(out["cpsr"] & 0xF0000000, 0x20000000, "SBCS with C flags")

    # MOVS R0,#0 with rot=0 preserves C=1,V=1 and sets Z=1
    out = run([enc_dp(ARM_OP_MOV, rd=0, imm8=0, is_imm=True, S=1)], {},
              cpsr=0x30000000)
    check_eq(out["regs"][0], 0, "MOVS result")
    check_eq(out["cpsr"] & 0xF0000000, 0x70000000, "MOVS preserve C/V")

    # Logical with rotated immediate sets C from operand bit31:
    # TST R0, #0x80000000 (imm8=2, rot=1 -> ROR 2) with R0=0x80000000
    # => result 0x80000000: N=1,Z=0,C=1,V preserved (0)
    out = run([enc_dp(ARM_OP_TST, rn=0, imm8=2, rot=1, is_imm=True, S=1)],
              {0: 0x80000000})
    check_eq(out["cpsr"] & 0xF0000000, 0xA0000000, "TST rotated imm C from bit31")
    # MVNS with rotated immediate: operand bit31=1 -> C=1 although result=0x7FFFFFFF
    # MVN R0, #0x80000000 = 0x7FFFFFFF => N=0,Z=0,C=1,V preserved (V=1 -> 0x3...)
    out = run([enc_dp(ARM_OP_MVN, rd=0, imm8=2, rot=1, is_imm=True, S=1)], {},
              cpsr=0x10000000)
    check_eq(out["regs"][0], 0x7FFFFFFF, "MVNS rotated result")
    check_eq(out["cpsr"] & 0xF0000000, 0x30000000, "MVNS carry from operand bit31")


@test
def test_arm_rejections():
    addr = 0x1000
    good = enc_dp(ARM_OP_ADD, rd=0, rn=1, rm=2)
    cases = {
        "LDM_PC": 0xE8BD8010,           # POP {R4,PC}: ARM LDM with PC load
        "CDP": 0xEE000000,              # coprocessor data processing
        "LDC": 0xED900000,              # coprocessor load
        "BLX_imm": 0xFA000001,          # BLX immediate
        "rn_PC": enc_dp(ARM_OP_ADD, rd=0, rn=15, rm=1),
        "rm_PC": enc_dp(ARM_OP_ADD, rd=0, rn=1, rm=15),
        "MOV_rm_PC": enc_dp(ARM_OP_MOV, rd=0, rm=15),
        "MOVS_PC": enc_dp(ARM_OP_MOV, rd=15, rm=1, S=1),
        "ADDS_PC": enc_dp(ARM_OP_ADD, rd=15, rn=1, rm=2, S=1),
        "MUL_Rd_PC": 0xE00F0291,
        "MUL_Rs_PC": 0xE0000F91,
        "UMULL_same": 0xE0811091,       # RdHi == RdLo
        "UMULL_RdHi_PC": 0xE08F0091,
        "MRS_PC": 0xE10FF000,
        "MSR_control": 0xE321F0D3,      # control-field write rejected
        "MSR_reg_control": 0xE121F000,
        "MRC_PC": 0xEE1FF010,
        "SVC_cond": 0x1F000011,         # SVC with cond != AL rejected
        "BX_PC": enc_bx(15),
        "BX_cond": enc_bx(3, cond=0x0), # conditional BX not in subset
        "BLX_cond": enc_bx(3, link=True, cond=0x1),
        "test_no_S": enc_dp(ARM_OP_CMP, rn=0, rm=1, S=0),  # MSR-like, not CMP
        "test_nonzero_SBZ": enc_dp(ARM_OP_TST, rd=3, rn=0, rm=1, S=1),
        "LDRH_reg": 0xE19100B2,
        "LDR_PC": 0xE59FF000,           # load into PC
        "SWP": 0xE1000090,
        "LDRD": 0xE1C100D0,
        "PLD": 0xF5D1F000,
        "shifted_rm_PC": (0xE << 28) | (0x4 << 21) | (1 << 16) | (0 << 12) | (1 << 4) | 15,
        "shifted_rs_PC": (0xE << 28) | (0x4 << 21) | (1 << 16) | (15 << 8) | (1 << 4) | 2,
        "undefined_space": 0xE7F000F0,
    }
    for name, word in cases.items():
        blk = compile_block(put32([word]), addr)
        assert not blk["ok"], f"{name} ({word:#010x}) should be rejected"
        assert blk["host"] == b"" and blk["bytes"] == 0 and blk["instrs"] == 0

    # Valid instruction followed by unsupported -> whole block rejected.
    blk = compile_block(put32([good, 0xEE000000]), addr)
    assert not blk["ok"], "block with trailing CDP must be rejected"
    assert blk["host"] == b"" and blk["bytes"] == 0 and blk["instrs"] == 0

    # Valid instruction then conditionally executed BX -> rejected.
    blk = compile_block(put32([good, enc_bx(3, cond=0x1)]), addr)
    assert not blk["ok"], "block with conditional BX must be rejected"

    # Valid instruction then supported branch -> accepted.
    blk = compile_block(put32([good, enc_branch(0x10)]), addr)
    assert blk["ok"] and blk["instrs"] == 2


# ----------------------------------------------------------------------------
# Explicit Thumb tests
# ----------------------------------------------------------------------------

@test
def test_thumb_fallthrough_and_flags():
    addr = 0x1000
    # MOV R0,#0x12 ; ADD R0,#3 ; SUB R1,R0,#1 (format 2 imm3)
    words = [
        thumb_fmt3(0, 0, 0x12),
        thumb_fmt3(2, 0, 3),
        thumb_fmt2(1, 1, 0, 1, True),
    ]
    blk = compile_block(put16(words), addr, thumb=True)
    assert blk["ok"], "thumb block supported"
    check_eq(blk["bytes"], 6, "bytesConsumed")
    check_eq(blk["instrs"], 3, "instrs")
    regs = [0] * 16
    regs[15] = addr + 2
    out = a64.run(blk["host"], regs, 0x20)
    check_eq(out["regs"][0], 0x15, "R0")
    check_eq(out["regs"][1], 0x14, "R1")
    check_eq(out["regs"][15], addr + 6 + 2, "R15")
    check_eq(out["instrcount"], 3, "InstrCount")
    assert (out["cpsr"] & 0x20) != 0, "T bit preserved"
    assert (out["cpsr"] & 0xF0000000) == 0x20000000, "flags after 0x15-1 (C=1)"

    # MOV imm8 preserves C and V, sets N/Z
    blk = compile_block(put16([thumb_fmt3(0, 2, 0)]), addr, thumb=True)
    assert blk["ok"]
    init = 0x20 | 0x30000000  # C=1, V=1, T=1
    out = a64.run(blk["host"], regs, init)
    assert (out["cpsr"] & 0xF0000000) == 0x70000000, f"MOVS flags {out['cpsr']:#x}"
    assert (out["cpsr"] & 0x20) != 0


@test
def test_thumb_cap_and_r15():
    addr = 0x2000
    words = [thumb_fmt3(0, 0, 1) for _ in range(40)]
    blk = compile_block(put16(words), addr, thumb=True, max_bytes=160)
    assert blk["ok"]
    check_eq(blk["instrs"], 32, "thumb cap instrs")
    check_eq(blk["bytes"], 64, "thumb cap bytes")
    regs = [0] * 16
    regs[15] = addr + 2
    out = a64.run(blk["host"], regs, 0x20)
    check_eq(out["regs"][15], addr + 64 + 2, "thumb cap R15")
    check_eq(out["instrcount"], 32, "thumb cap InstrCount")


@test
def test_thumb_format5_and_sp():
    addr = 0x1000
    # MOV R8, R1 ; ADD R0, R8 ; CMP R8, R9 ; ADD SP, #16
    words = [
        thumb_fmt5(2, 8, 1),     # MOV R8, R1 (no flags)
        thumb_fmt5(0, 0, 8),     # ADD R0, R8 (no flags)
        thumb_fmt5(1, 8, 9),     # CMP R8, R9 (flags N,Z,C,V)
        thumb_sp_add(False, 16), # ADD SP, #16 (no flags)
    ]
    code = put16(words)
    blk = compile_block(code, addr, thumb=True)
    assert blk["ok"], "format5/SP block supported"
    regs = [0] * 16
    regs[0] = 0x100
    regs[1] = 0x100
    regs[8] = 0x100
    regs[9] = 0x200
    regs[13] = 0x7000
    regs[15] = addr + 2
    init_cpsr = 0x20 | 0x10000000  # V=1 preserved by CMP? CMP overwrites all: 0x100-0x200 = -0x100 -> N=1,C=0,V=0,Z=0
    out = a64.run(blk["host"], regs, init_cpsr)
    check_eq(out["regs"][8], 0x100, "R8")
    check_eq(out["regs"][0], 0x200, "R0")
    check_eq(out["regs"][13], 0x7010, "SP")
    check_eq(out["regs"][15], addr + 8 + 2, "R15")
    check_eq(out["cpsr"] & 0xF0000000, 0x80000000, "CMP flags")
    check_eq(out["instrcount"], 4, "InstrCount")

    # High MOV/ADD must not alter flags
    blk = compile_block(put16([thumb_fmt5(2, 8, 1), thumb_fmt5(0, 0, 8)]), addr, thumb=True)
    assert blk["ok"]
    out = a64.run(blk["host"], regs, 0x20 | 0xF0000000)
    check_eq(out["cpsr"], 0x20 | 0xF0000000, "high MOV/ADD preserve flags")


@test
def test_thumb_conditional_branches():
    addr = 0x1000
    regs = [0] * 16
    regs[15] = addr + 2
    for cond in range(14):
        target = addr + 0x40
        w = thumb_bcond(cond, target - (addr + 4))
        blk = compile_block(put16([w]), addr, thumb=True)
        assert blk["ok"], f"thumb cond {cond}"
        for nzcv in range(16):
            cpsr = (nzcv << 28) | 0x20
            out = a64.run(blk["host"], regs, cpsr)
            taken = cond_passed(cond, cpsr)
            exp_r15 = (target + 2) if taken else (addr + 4)
            check_eq(out["regs"][15], exp_r15,
                     f"Thumb Bcond={cond} nzcv={nzcv:04b} taken={taken} R15")
            check_eq(out["cpsr"], cpsr, "Thumb branch CPSR unchanged")
            check_eq(out["instrcount"], 1, "Thumb branch instrCount")

    # Unconditional B
    target = addr + 0x80
    blk = compile_block(put16([thumb_b(target - (addr + 4))]), addr, thumb=True)
    assert blk["ok"]
    out = a64.run(blk["host"], regs, 0x20)
    check_eq(out["regs"][15], target + 2, "Thumb B R15")
    check_eq(out["instrcount"], 1, "Thumb B instrCount")


@test
def test_thumb_bx():
    addr = 0x1000
    regs = [0] * 16
    regs[15] = addr + 2
    # BX R3 to ARM
    blk = compile_block(put16([thumb_bx(3)]), addr, thumb=True)
    assert blk["ok"]
    regs[3] = 0x3000
    out = a64.run(blk["host"], regs, 0x20)
    check_eq(out["regs"][15], 0x3004, "Thumb BX->ARM R15")
    assert (out["cpsr"] & 0x20) == 0, "T cleared"
    check_eq(out["instrcount"], 1, "BX instrCount")
    # BX R3 staying Thumb
    regs[3] = 0x3001
    out = a64.run(blk["host"], regs, 0x20)
    check_eq(out["regs"][15], 0x3002, "Thumb BX->Thumb R15")
    assert (out["cpsr"] & 0x20) != 0, "T set"
    # BX LR
    regs[14] = 0x1231
    blk2 = compile_block(put16([thumb_bx(14)]), addr, thumb=True)
    assert blk2["ok"]
    out = a64.run(blk2["host"], regs, 0x20)
    check_eq(out["regs"][15], 0x1232, "Thumb BX LR R15")


@test
def test_thumb_rejections():
    addr = 0x1000
    good = thumb_fmt3(0, 0, 1)
    cases = {
        "UDF": 0xDE00,
        "LDM_base_in_list": 0xC801,      # LDMIA r0!, {r0}
        "STM_base_in_list": 0xC001,      # STMIA r0!, {r0}
        "POP_empty": 0xBC00,             # POP {} empty register list
        "BX_PC": thumb_bx(15),
        "ADD_lowlow_fmt5": thumb_fmt5(0, 0, 1),
        "LDRSB_reg": 0x5680,
        "LDRSH_reg": 0x5E80,
        "thumb2_prefix": 0xF000,
        "thumb2_prefix_11101": 0xE800,
        "bl_prefix_11111": 0xF800,
        "BLX_pair_odd": None,            # handled below as a pair
    }
    for name, hw in cases.items():
        if hw is None:
            continue
        blk = compile_block(put16([hw]), addr, thumb=True)
        assert not blk["ok"], f"{name} ({hw:#06x}) should be rejected"
        assert blk["host"] == b"" and blk["bytes"] == 0 and blk["instrs"] == 0

    # Thumb BLX pair with an odd immediate is undefined on ARM9 -> rejected.
    blk = compile_block(put16([0xF000, 0xE801]), addr, thumb=True)
    assert not blk["ok"], "Thumb BLX pair with odd target should be rejected"

    # Real Thumb-2 32-bit encodings (prefix 11101) are rejected whole-block.
    blk = compile_block(put16([0xE800, 0x0000]), addr, thumb=True)
    assert not blk["ok"]
    # A BL prefix followed by a non-suffix halfword is a Thumb-2 encoding.
    blk = compile_block(put16([0xF000, 0x0000]), addr, thumb=True)
    assert not blk["ok"]

    blk = compile_block(put16([good, 0xDE00]), addr, thumb=True)
    assert not blk["ok"], "thumb valid+unsupported rejected"
    blk = compile_block(put16([good, thumb_b(0x10)]), addr, thumb=True)
    assert blk["ok"] and blk["instrs"] == 2


# ----------------------------------------------------------------------------
# Differential tests against Unicorn ARM core
# ----------------------------------------------------------------------------

EDGE_VALUES = [
    0x00000000, 0x00000001, 0x00000002, 0xFFFFFFFF, 0xFFFFFFFE,
    0x80000000, 0x7FFFFFFF, 0x80000001, 0x7FFFFFFE, 0x0000FFFF,
    0xFFFF0000, 0x12345678, 0xDEADBEEF, 0x55555555, 0xAAAAAAAA,
]


def rand_val(rng):
    if rng.random() < 0.5:
        return rng.choice(EDGE_VALUES)
    return rng.getrandbits(32)


@test
def test_arm_alu_differential():
    rng = random.Random(0xF11F0001)
    addr = 0x1000
    total = 0
    for opcode in sorted(ARM_OP_NAMES.keys()):
        is_test = opcode in ARM_TEST_OPS
        for is_imm in (False, True):
            s_values = [1] if is_test else [0, 1]
            for S in s_values:
                cases = 10 if not is_imm else 16
                for idx in range(cases):
                    rd = rng.randrange(0, 8)
                    rn = rng.randrange(0, 8)
                    rm = rng.randrange(0, 8)
                    if opcode in ARM_TEST_OPS:
                        rd = 0
                    if opcode in ARM_MOVE_OPS:
                        rn = 0
                    rot = rng.randrange(0, 16) if is_imm else 0
                    imm8 = rng.randrange(0, 256)
                    if idx == 0 and is_imm:
                        rot, imm8 = 0, 0
                    if idx == 1 and is_imm:
                        rot, imm8 = 15, 0xFF
                    word = enc_dp(opcode, rd=rd, rn=rn, rm=rm, imm8=imm8, rot=rot,
                                  is_imm=is_imm, S=S)
                    regs = [rand_val(rng) for _ in range(15)] + [addr + 4]
                    nzcv = rng.randrange(16)
                    init_cpsr = (nzcv << 28) | 0x80  # keep a non-flag bit to check preservation

                    blk = compile_block(put32([word]), addr)
                    if not blk["ok"]:
                        fail(f"ARM ALU not supported: {ARM_OP_NAMES[opcode]} imm={is_imm} "
                             f"S={S} word={word:#010x}")
                    if blk["instrs"] != 1 or blk["bytes"] != 4:
                        fail(f"bad metadata for {word:#010x}: {blk}")
                    out = a64.run(blk["host"], regs, init_cpsr)
                    try:
                        ref_regs, ref_cpsr = ref_arm.run(word, regs, nzcv << 28)
                    except UcError as ex:
                        fail(f"ARM reference failed for {ARM_OP_NAMES[opcode]} "
                             f"word={word:#010x} imm={is_imm} S={S}: {ex}")

                    for r in range(15):
                        if out["regs"][r] != ref_regs[r]:
                            fail(f"ARM {ARM_OP_NAMES[opcode]} imm={is_imm} S={S} "
                                 f"word={word:#010x} nzcv={nzcv:#x} R{r}: "
                                 f"got {out['regs'][r]:#010x} ref {ref_regs[r]:#010x} "
                                 f"regs_in={[hex(x) for x in regs[:8]]}")
                    if flags_of(out["cpsr"]) != flags_of(ref_cpsr):
                        fail(f"ARM {ARM_OP_NAMES[opcode]} imm={is_imm} S={S} "
                             f"word={word:#010x} nzcv_in={nzcv:#x} flags: "
                             f"got {flags_of(out['cpsr']):#x} ref {flags_of(ref_cpsr):#x} "
                             f"regs_in={[hex(x) for x in regs[:8]]}")
                    if (out["cpsr"] & 0x0FFFFFFF) != 0x80:
                        fail(f"CPSR non-flag bits not preserved: {out['cpsr']:#x}")
                    if out["regs"][15] != addr + 8:
                        fail(f"R15 exit: {out['regs'][15]:#x}")
                    if out["instrcount"] != 1:
                        fail(f"InstrCount: {out['instrcount']}")
                    total += 1
    print(f"    [ARM ALU differential: {total} cases vs Unicorn ARM]")


@test
def test_thumb_alu_differential():
    rng = random.Random(0x7B1D0002)
    addr = 0x1000
    total = 0

    def run_case(hw, desc):
        nonlocal total
        regs = [rand_val(rng) for _ in range(15)] + [addr + 2]
        nzcv = rng.randrange(16)
        init_cpsr = (nzcv << 28) | 0x20 | 0x80
        blk = compile_block(put16([hw]), addr, thumb=True)
        if not blk["ok"]:
            fail(f"Thumb ALU not supported: {desc} hw={hw:#06x}")
        if blk["instrs"] != 1 or blk["bytes"] != 2:
            fail(f"bad Thumb metadata for {hw:#06x}: {blk}")
        out = a64.run(blk["host"], regs, init_cpsr)
        ref_regs, ref_cpsr = ref_thumb.run(hw, regs, nzcv << 28)
        for r in range(15):
            if out["regs"][r] != ref_regs[r]:
                fail(f"Thumb {desc} hw={hw:#06x} nzcv={nzcv:#x} R{r}: "
                     f"got {out['regs'][r]:#010x} ref {ref_regs[r]:#010x} "
                     f"regs_in={[hex(x) for x in regs[:8]]}")
        if flags_of(out["cpsr"]) != flags_of(ref_cpsr):
            fail(f"Thumb {desc} hw={hw:#06x} nzcv_in={nzcv:#x} flags: "
                 f"got {flags_of(out['cpsr']):#x} ref {flags_of(ref_cpsr):#x} "
                 f"regs_in={[hex(x) for x in regs[:8]]}")
        if (out["cpsr"] & 0x0FFFFFFF) != (0x20 | 0x80):
            fail(f"Thumb CPSR non-flag bits not preserved: {out['cpsr']:#x}")
        if out["regs"][15] != addr + 4:
            fail(f"Thumb R15 exit: {out['regs'][15]:#x}")
        if out["instrcount"] != 1:
            fail(f"Thumb InstrCount: {out['instrcount']}")
        total += 1

    # Format 3: MOV/CMP/ADD/SUB imm8
    for op in range(4):
        for _ in range(14):
            rd = rng.randrange(8)
            imm = rng.choice([0, 1, 0x7F, 0x80, 0xFF, rng.randrange(256)])
            hw = thumb_fmt3(op, rd, imm)
            desc = ["MOV", "CMP", "ADD", "SUB"][op] + f" #{imm}"
            run_case(hw, desc)

    # Format 2: ADD/SUB register / imm3
    for sub in (0, 1):
        for is_imm in (False, True):
            for _ in range(10):
                rd, rn = rng.randrange(8), rng.randrange(8)
                operand = rng.choice([0, 1, 7, rng.randrange(8)])
                hw = thumb_fmt2(sub, rd, rn, operand, is_imm)
                desc = ("SUB" if sub else "ADD") + (" imm3" if is_imm else " reg")
                run_case(hw, desc)

    # Format 4: ALU operations (excluding MUL/shifts/neg)
    alu_names = {0x0: "AND", 0x1: "EOR", 0x5: "ADC", 0x6: "SBC", 0x8: "TST",
                 0xA: "CMP", 0xB: "CMN", 0xC: "ORR", 0xE: "BIC", 0xF: "MVN"}
    for alu, name in alu_names.items():
        for _ in range(14):
            rd, rm = rng.randrange(8), rng.randrange(8)
            hw = thumb_fmt4(alu, rd, rm)
            run_case(hw, f"{name} fmt4")

    # Format 5: ADD/CMP/MOV high registers
    for op, name in ((0, "ADD hi"), (1, "CMP hi"), (2, "MOV hi")):
        for _ in range(14):
            while True:
                rd = rng.randrange(0, 15)
                rm = rng.randrange(0, 15)
                if rd >= 8 or rm >= 8:
                    break
            hw = thumb_fmt5(op, rd, rm)
            run_case(hw, name)

    # Format 13: ADD/SUB SP #imm
    for sub in (0, 1):
        for _ in range(6):
            imm = rng.randrange(0, 32) * 4
            hw = thumb_sp_add(sub, imm)
            run_case(hw, ("SUB" if sub else "ADD") + f" SP,#{imm}")

    print(f"    [Thumb ALU differential: {total} cases vs Unicorn ARM Thumb]")


# ----------------------------------------------------------------------------
# Driver
# ----------------------------------------------------------------------------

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
    COUNTS["a64_runs"] = a64.run_count
    print("-" * 60)
    print(f"Tests: {COUNTS['passed']} passed, {COUNTS['failed']} failed; "
          f"AArch64 block runs: {a64.run_count}")
    if FAILURES:
        print("FAILURES:")
        for name, msg in FAILURES:
            print(f"  - {name}: {msg}")
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
