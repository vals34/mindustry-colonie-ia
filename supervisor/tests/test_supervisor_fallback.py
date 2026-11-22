#!/usr/bin/env python3
import json
import os
import sys
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))

from config_protocol import ColonyConfig
from supervisor import EnvLLM, NullLLM, WriteGuard, decide, fallback_rules, make_llm


def state(**kwargs):
    base = {
        "core": {"health": 4000, "maxHealth": 4000, "copper": 800, "lead": 800, "silicon": 400},
        "stocks": {"copper": 800, "lead": 800, "silicon": 400},
        "colony": {"threat": 0, "nearestDist": 999, "bestRatio": 100, "contacts": 0},
        "threats": {},
    }
    for k, v in kwargs.items():
        if k in base and isinstance(base[k], dict) and isinstance(v, dict):
            base[k].update(v)
        else:
            base[k] = v
    return base


class FallbackTests(unittest.TestCase):
    def test_defense_when_core_hurt(self):
        cfg = fallback_rules(state(core={"health": 2000, "maxHealth": 4000}))
        self.assertEqual(cfg.stance_force, 1)
        self.assertLessEqual(cfg.ret_pct, 50)

    def test_defense_when_threat_high(self):
        cfg = fallback_rules(state(colony={"threat": 3, "nearestDist": 8}))
        self.assertEqual(cfg.stance_force, 1)

    def test_raid_only_on_weak_target(self):
        calm = fallback_rules(state())
        self.assertEqual(calm.stance_force, -1)
        raid = fallback_rules(state(colony={"threat": 0, "bestRatio": 30, "contacts": 1}))
        self.assertEqual(raid.stance_force, 2)

    def test_low_stocks_raise_miner_thresholds(self):
        cfg = fallback_rules(state(stocks={"copper": 50, "lead": 50, "silicon": 0}, core={"copper": 50, "lead": 50, "silicon": 0}))
        self.assertGreaterEqual(cfg.thr_cu, 400)
        self.assertGreaterEqual(cfg.thr_pb, 400)

    def test_guard_forbids_raid_under_threat_even_if_llm_asks(self):
        class EvilLLM:
            def propose(self, st, current):
                current.stance_force = 2
                return current

        cfg, note = decide(state(core={"health": 1000, "maxHealth": 4000}, colony={"threat": 3}), EvilLLM())
        self.assertEqual(cfg.stance_force, 1)
        self.assertIn("garde-fou", note)

    def test_write_guard_rate_and_signature(self):
        g = WriteGuard(min_interval_s=5)
        cfg = ColonyConfig()
        ok, _ = g.allow(cfg, now=10)
        self.assertTrue(ok)
        g.mark(cfg, now=10)
        ok, why = g.allow(cfg, now=12)
        self.assertFalse(ok)
        self.assertIn("inchangé", why)
        other = ColonyConfig(ret_pct=75)
        ok, why = g.allow(other, now=12)
        self.assertFalse(ok)
        self.assertIn("fréquence", why)
        ok, _ = g.allow(other, now=16)
        self.assertTrue(ok)

    def test_make_llm_without_key_is_null(self):
        os.environ.pop("COLONY_LLM_API_KEY", None)
        os.environ.pop("OPENAI_API_KEY", None)
        llm, desc = make_llm()
        self.assertIsInstance(llm, NullLLM)
        self.assertIn("pas de clé", desc)
        self.assertEqual(llm.propose({}, ColonyConfig()).thr_cu, 500)

    def test_env_llm_override_json_only(self):
        os.environ["COLONY_LLM_OVERRIDE"] = json.dumps({"ret_pct": 60, "stance_force": 0})
        try:
            out = EnvLLM("fake-key").propose({}, ColonyConfig())
            self.assertEqual(out.ret_pct, 60)
            self.assertEqual(out.stance_force, 0)
        finally:
            os.environ.pop("COLONY_LLM_OVERRIDE", None)


if __name__ == "__main__":
    unittest.main()
