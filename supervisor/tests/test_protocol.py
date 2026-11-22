#!/usr/bin/env python3
import sys
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))

from config_protocol import (
    ADDR_CHECKSUM,
    ADDR_ENABLED,
    ADDR_HEARTBEAT,
    ADDR_RET_PCT,
    ADDR_VERSION,
    HEARTBEAT_STALE_TICKS,
    ColonyConfig,
    ProtocolError,
    count_mlog_instructions,
    generate_writer_mlog,
    validate_mlog_patch,
)


class ProtocolTests(unittest.TestCase):
    def test_defaults_checksum_and_roundtrip(self):
        cfg = ColonyConfig()
        self.assertEqual(cfg.checksum(), 500 + 500 + 400 + 200 + 60 + 40 + 20 + 100)
        mem = cfg.to_memory(heartbeat=1200)
        again = ColonyConfig.from_memory(mem, now=1200)
        self.assertEqual(again.checksum(), cfg.checksum())
        self.assertEqual(again.ret_pct, 100)

    def test_stale_heartbeat_rejected(self):
        cfg = ColonyConfig()
        mem = cfg.to_memory(heartbeat=10)
        with self.assertRaises(ProtocolError):
            ColonyConfig.from_memory(mem, now=10 + HEARTBEAT_STALE_TICKS + 1)

    def test_bad_checksum_rejected(self):
        cfg = ColonyConfig()
        mem = cfg.to_memory(heartbeat=1)
        mem[ADDR_CHECKSUM] = mem[ADDR_CHECKSUM] + 1
        with self.assertRaises(ProtocolError):
            ColonyConfig.from_memory(mem, now=1)

    def test_inactive_or_wrong_version(self):
        cfg = ColonyConfig()
        mem = cfg.to_memory(heartbeat=1)
        mem[ADDR_ENABLED] = 0
        with self.assertRaises(ProtocolError):
            ColonyConfig.from_memory(mem, now=1)
        mem[ADDR_ENABLED] = 1
        mem[ADDR_VERSION] = 2
        with self.assertRaises(ProtocolError):
            ColonyConfig.from_memory(mem, now=1)

    def test_bounds(self):
        with self.assertRaises(ProtocolError):
            ColonyConfig(raid_ratio=0).validate()
        with self.assertRaises(ProtocolError):
            ColonyConfig(thr_near=80, thr_far=20).validate()
        clamped = ColonyConfig(raid_ratio=0, ret_pct=250, stance_force=9, thr_near=80, thr_far=20).clamp()
        self.assertEqual(clamped.raid_ratio, 1)
        self.assertEqual(clamped.ret_pct, 100)
        self.assertEqual(clamped.stance_force, -1)
        self.assertEqual(clamped.thr_near, clamped.thr_far)

    def test_writer_mlog_is_short_and_parseable(self):
        src = generate_writer_mlog(ColonyConfig(ret_pct=75, generation=4), heartbeat="@tick")
        self.assertIn("# colony-config-writer", src)
        self.assertIn("write v cell2 12", src)
        self.assertLessEqual(count_mlog_instructions(src), 40)
        self.assertLessEqual(validate_mlog_patch(src), 1000)
        # heartbeat uses @time, checksum is a literal
        self.assertIn("set v @tick", src)

    def test_patch_limit(self):
        lines = [f"set x {i}" for i in range(1001)]
        with self.assertRaises(ProtocolError):
            validate_mlog_patch("\n".join(lines))
        self.assertEqual(count_mlog_instructions("label:\n# c\nset x 1\n"), 1)

    def test_custom_ret_pct_in_memory(self):
        cfg = ColonyConfig(ret_pct=75)
        mem = cfg.to_memory(heartbeat=50)
        self.assertEqual(mem[ADDR_RET_PCT], 75)
        self.assertEqual(ColonyConfig.from_memory(mem, now=50).ret_pct, 75)


if __name__ == "__main__":
    unittest.main()
