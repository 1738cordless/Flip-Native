#!/usr/bin/env python3
"""Unicorn coverage for StaticAot native memory-helper codegen."""
import ctypes
import os
import struct
import subprocess
import sys
from pathlib import Path

from unicorn import Uc, UC_ARCH_ARM64, UC_MODE_ARM, UC_HOOK_CODE
from unicorn.arm64_const import UC_ARM64_REG_PC, UC_ARM64_REG_SP, UC_ARM64_REG_X0, UC_ARM64_REG_X1, UC_ARM64_REG_X2, UC_ARM64_REG_X3, UC_ARM64_REG_X4, UC_ARM64_REG_X30

ROOT = Path(__file__).resolve().parents[1]
CPP = ROOT / "android/app/src/main/cpp"
DLL = Path(os.environ.get("TMPDIR", "E:/Hermes/profiles/coder/cache/scratch")) / "flip_static_aot_memory_test.dll"

subprocess.run([
    "g++", "-std=c++17", "-shared", "-static", "-O2", "-I", str(CPP),
    str(ROOT / "tests/static_aot_bridge.cpp"),
    str(CPP / "StaticAot/ArmDecode.cpp"),
    str(CPP / "StaticAot/AArch64Emitter.cpp"),
    str(CPP / "StaticAot/StaticAotCodegen.cpp"),
    "-o", str(DLL),
], check=True)
lib = ctypes.CDLL(str(DLL))
lib.aot_compile.restype = ctypes.c_int
lib.aot_compile.argtypes = [ctypes.c_char_p, ctypes.c_uint32, ctypes.c_uint32, ctypes.c_int,
                            ctypes.c_char_p, ctypes.c_uint32,
                            ctypes.POINTER(ctypes.c_uint32), ctypes.POINTER(ctypes.c_uint32),
                            ctypes.POINTER(ctypes.c_uint32), ctypes.POINTER(ctypes.c_uint32)]

CODE, STATE, HELPER, STOP = 0x100000, 0x200000, 0x300000, 0x400000
MEMHELPER_ADDR = HELPER
SHIFTHELPER_ADDR = HELPER + 4
SPECIALHELPER_ADDR = HELPER + 8
CYCLEHELPER_ADDR = HELPER + 12
# Runtime helper ABI operations (kept in lock-step with StaticAotRuntime.h).
READ8, READ16, READ32, READ32S = 0, 1, 2, 3
WRITE8, WRITE16, WRITE32, WRITE32S = 4, 5, 6, 7
CYC_CODE, CYC_INTERNAL, CYC_DATALOAD, CYC_DATASTORE, CYC_ARM7MUL, CYC_DATALOAD_POSTJUMP = 0, 1, 2, 3, 4, 5
STATE_BYTES = 128


def compile_block(words, thumb=False, addr=0x1000):
    fmt = "<" + ("H" if thumb else "I") * len(words)
    guest = struct.pack(fmt, *words)
    out = ctypes.create_string_buffer(1 << 16)
    size = ctypes.c_uint32(); consumed = ctypes.c_uint32(); instrs = ctypes.c_uint32(); memops = ctypes.c_uint32()
    ok = lib.aot_compile(guest, len(guest), addr, int(thumb), out, len(out),
                         ctypes.byref(size), ctypes.byref(consumed), ctypes.byref(instrs), ctypes.byref(memops))
    return ok, bytes(out.raw[:size.value]), consumed.value, instrs.value, memops.value


class Runner:
    def __init__(self):
        self.uc = Uc(UC_ARCH_ARM64, UC_MODE_ARM)
        for base in (CODE, STATE, HELPER, STOP): self.uc.mem_map(base, 0x1000)
        self.uc.mem_write(HELPER, struct.pack("<IIII", 0xD65F03C0, 0xD65F03C0, 0xD65F03C0, 0xD65F03C0))
        self.uc.mem_write(STOP, struct.pack("<I", 0xD65F03C0))
        self.uc.hook_add(UC_HOOK_CODE, self._hook, begin=MEMHELPER_ADDR, end=MEMHELPER_ADDR)
        self.uc.hook_add(UC_HOOK_CODE, self._hook_cycle, begin=CYCLEHELPER_ADDR, end=CYCLEHELPER_ADDR)
        self.uc.hook_add(UC_HOOK_CODE, lambda u,a,s,d: u.emu_stop(), begin=STOP, end=STOP)
        self.memory = {}
        self.calls = []
        self.cycle_calls = []

    def _read(self, addr, size):
        return sum(self.memory.get((addr + i) & 0xFFFFFFFF, 0) << (8 * i) for i in range(size))

    def _write(self, addr, value, size):
        for i in range(size): self.memory[(addr + i) & 0xFFFFFFFF] = (value >> (8 * i)) & 0xFF

    def _hook(self, uc, address, size, _):
        op = uc.reg_read(UC_ARM64_REG_X1) & 0xFFFFFFFF
        addr = uc.reg_read(UC_ARM64_REG_X2) & 0xFFFFFFFF
        value = uc.reg_read(UC_ARM64_REG_X3) & 0xFFFFFFFF
        self.calls.append((op, addr, value))
        raw = bytearray(uc.mem_read(STATE, STATE_BYTES))
        struct.pack_into("<II", raw, 120, 0, 1)  # Status=0, DataCycles=1
        uc.mem_write(STATE, bytes(raw))
        if op in (READ8, READ16, READ32, READ32S):
            width = (1, 2, 4, 4)[op]
            if width == 4:
                raw = self._read(addr & ~3, 4)
                shift = (addr & 3) * 8
                result = raw if shift == 0 else ((raw >> shift) | (raw << (32 - shift))) & 0xFFFFFFFF
            else:
                result = self._read(addr, width)
            uc.reg_write(UC_ARM64_REG_X0, result)
        elif op in (WRITE8, WRITE16, WRITE32, WRITE32S):
            width = (1, 2, 4, 4)[op - WRITE8]
            self._write(addr, value, width)
            uc.reg_write(UC_ARM64_REG_X0, 0)
        else:
            uc.reg_write(UC_ARM64_REG_X0, 0)
        uc.reg_write(UC_ARM64_REG_PC, uc.reg_read(UC_ARM64_REG_X30))

    def _hook_cycle(self, uc, address, size, _):
        op = uc.reg_read(UC_ARM64_REG_X1) & 0xFFFFFFFF
        a1 = uc.reg_read(UC_ARM64_REG_X2) & 0xFFFFFFFF
        instr_addr = uc.reg_read(UC_ARM64_REG_X4) & 0xFFFFFFFF
        self.cycle_calls.append((op, a1, instr_addr))
        raw = bytearray(uc.mem_read(STATE, STATE_BYTES))
        cpsr = struct.unpack_from("<I", raw, 64)[0]
        cycles = struct.unpack_from("<i", raw, 68)[0]
        thumb = (cpsr & 0x20) != 0
        cc = 0 if (thumb and (instr_addr & 2)) else 1
        dc = 1
        if op == CYC_CODE:
            add = cc
        elif op == CYC_INTERNAL:
            add = cc + a1
        elif op in (CYC_DATALOAD, CYC_DATASTORE):
            add = max(cc + dc - 6, max(cc, dc))
        elif op == CYC_DATALOAD_POSTJUMP:
            add = dc
        else:
            add = 0
        struct.pack_into("<i", raw, 68, cycles + add)
        struct.pack_into("<I", raw, 72, cc)
        uc.mem_write(STATE, bytes(raw))
        uc.reg_write(UC_ARM64_REG_X0, 0)
        uc.reg_write(UC_ARM64_REG_PC, uc.reg_read(UC_ARM64_REG_X30))

    def run(self, host, regs, cpsr=0):
        self.calls.clear()
        self.cycle_calls.clear()
        self.uc.mem_write(CODE, host)
        state = struct.pack("<16I4I5Q2I", *[x & 0xFFFFFFFF for x in regs], cpsr, 0, 0, 0,
                            0, MEMHELPER_ADDR, SHIFTHELPER_ADDR, SPECIALHELPER_ADDR,
                            CYCLEHELPER_ADDR, 0, 0)
        self.uc.mem_write(STATE, state)
        self.uc.reg_write(UC_ARM64_REG_X0, STATE)
        self.uc.reg_write(UC_ARM64_REG_X30, STOP)
        self.uc.reg_write(UC_ARM64_REG_SP, STATE + 0x800)
        self.uc.emu_start(CODE, 0)
        raw = self.uc.mem_read(STATE, STATE_BYTES)
        vals = struct.unpack("<16I4I5Q2I", raw)
        return list(vals[:16]), vals[16], vals[19]


def check(name, words, setup, expected, thumb=False):
    ok, host, consumed, instrs, memops = compile_block(words, thumb)
    assert ok == 1, f"{name}: rejected"
    assert consumed == len(words) * (2 if thumb else 4) and instrs == len(words)
    assert memops == expected["memops"], (name, memops)
    r = Runner(); regs = [0] * 16; regs[15] = 0x1000 + (2 if thumb else 4)
    setup(r, regs)
    out, _, ic = r.run(host, regs, 0x20 if thumb else 0)
    expected["verify"](r, out)
    assert ic == len(words)
    return r.calls


def main():
    # ARM LDR word, including architectural unaligned rotate.
    calls = check("arm ldr unaligned", [0xE5910001],
                  lambda r,g: (g.__setitem__(1, 0x2000), [r._write(0x2000+i, v, 1) for i,v in enumerate((0x11,0x22,0x33,0x44,0x55))]),
                  {"memops":1, "verify":lambda r,g: (_ for _ in ()).throw(AssertionError(hex(g[0]))) if g[0] != 0x11443322 else None})
    assert [x[0] for x in calls] == [READ32]

    # ARM STRB pre-index with writeback, then LDRH post-index with writeback.
    words = [0xE5E12003, 0xE0D130B2]
    def setup(r,g): g[1]=0x3000; g[2]=0xAABBCCDD; r._write(0x3003, 0x6655, 2)
    def verify(r,g):
        assert r._read(0x3003,1)==0xDD and g[1]==0x3005 and g[3]==0x66DD
    calls = check("arm pre post", words, setup, {"memops":2,"verify":verify})
    assert [x[0] for x in calls] == [WRITE8, READ16]

    # Thumb literal LDR and immediate STRH.
    def setup_thumb(r,g):
        r._write(0x1008, 0xDEADBEEF, 4); g[1]=0x5000; g[2]=0x1234ABCD
    def verify_thumb(r,g): assert g[0]==0xDEADBEEF and r._read(0x5002,2)==0xABCD
    check("thumb single", [0x4801, 0x804A], setup_thumb, {"memops":2,"verify":verify_thumb}, True)

    # ARM PUSH/POP without PC use sequential bus operations and one timing completion each.
    def setup_multi(r,g): g[4]=0x44444444; g[14]=0xEEEEEEEE; g[13]=0x7000
    def verify_multi(r,g): assert g[4]==0x44444444 and g[14]==0xEEEEEEEE and g[13]==0x7000
    calls = check("arm push pop", [0xE92D4010, 0xE8BD4010], setup_multi, {"memops":4,"verify":verify_multi})
    assert [x[0] for x in calls] == [WRITE32, WRITE32S, READ32, READ32S]

    # ARM LDM/STM cover no-writeback and writeback forms.
    def setup_arm_ldmstm(r,g):
        g[0]=0x11111111; g[2]=0x22222222; g[5]=0x8000; g[6]=0x9000
        r._write(0x9000, 0xAAAAAAAA, 4); r._write(0x9004, 0xBBBBBBBB, 4)
    def verify_arm_ldmstm(r,g):
        assert r._read(0x8000,4)==0x11111111 and r._read(0x8004,4)==0x22222222
        assert g[1]==0xAAAAAAAA and g[3]==0xBBBBBBBB and g[5]==0x8000 and g[6]==0x9000
    check("arm ldm stm no wb", [0xE8850005, 0xE896000A], setup_arm_ldmstm,
          {"memops":4,"verify":verify_arm_ldmstm})

    def verify_arm_wb(r,g):
        assert g[5]==0x8008 and g[6]==0x9008 and g[1]==0xAAAAAAAA and g[3]==0xBBBBBBBB
    check("arm ldm stm wb", [0xE8A50005, 0xE8B6000A], setup_arm_ldmstm,
          {"memops":4,"verify":verify_arm_wb})

    # Remaining ARM multiple-transfer address modes: IB, DA and DB.
    def setup_modes(r,g): g[0]=0x10101010; g[1]=0x20202020; g[7]=0xD000
    calls = check("arm stmib", [0xE9870003], setup_modes,
                  {"memops":2,"verify":lambda r,g: None})
    assert [c[1] for c in calls if c[0] in (WRITE32, WRITE32S)] == [0xD004, 0xD008]
    calls = check("arm stmda", [0xE8070003], setup_modes,
                  {"memops":2,"verify":lambda r,g: None})
    assert [c[1] for c in calls if c[0] in (WRITE32, WRITE32S)] == [0xCFFC, 0xD000]
    def setup_db(r,g):
        g[7]=0xD000; r._write(0xCFF8,0xA0A0A0A0,4); r._write(0xCFFC,0xB0B0B0B0,4)
    calls = check("arm ldmdb wb", [0xE9370003], setup_db,
                  {"memops":2,"verify":lambda r,g: None})
    assert [c[1] for c in calls if c[0] in (READ32, READ32S)] == [0xCFF8, 0xCFFC]

    # Thumb register-offset byte accesses and implicit-writeback STMIA/LDMIA.
    def setup_thumb_multi(r,g):
        g[0]=0xCAFEBABE; g[1]=0x01020304; g[2]=3; g[3]=0xA000
        g[4]=0xB000; g[5]=0xC000
        r._write(0xA003, 0x7A, 1); r._write(0xC000, 0x11223344, 4); r._write(0xC004, 0x55667788, 4)
    def verify_thumb_multi(r,g):
        assert g[0]==0x7A and r._read(0xB000,4)==0x7A and r._read(0xB004,4)==0x01020304
        assert g[2]==0x11223344 and g[3]==0x55667788 and g[4]==0xB008 and g[5]==0xC008
    # LDRB r0,[r3,r2]; STMIA r4!,{r0,r1}; LDMIA r5!,{r2,r3}
    check("thumb reg and multiple", [0x5C98, 0xC403, 0xCD0C], setup_thumb_multi,
          {"memops":5,"verify":verify_thumb_multi}, True)

    # Unsupported/unpredictable cases reject the whole block without output.
    for word in (0xE4A10004, 0xE8B00003, 0xE8BD8010):
        ok, host, consumed, instrs, memops = compile_block([word])
        assert ok == 0 and not host and consumed == instrs == memops == 0

    print("PASS: Static AOT memory helper ABI (ARM/Thumb single + multiple + fallback)")
    return 0

if __name__ == "__main__":
    raise SystemExit(main())
