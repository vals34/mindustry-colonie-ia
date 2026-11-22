"""Protocole cell2 (v3) : adresses, checksum, bornes, génération de mlog écrivain."""

from __future__ import annotations

from dataclasses import asdict, dataclass, fields
from typing import Any

PROTOCOL_VERSION = 3
HEARTBEAT_STALE_TICKS = 3600  # 60 s à 60 ticks/s
WRITER_MARK = "# colony-config-writer"
DEFAULT_MIN_WRITE_INTERVAL_S = 5.0

# Adresses (doivent matcher reine-cerveau.mlog et PROTOCOL.md)
ADDR_VERSION = 0
ADDR_HEARTBEAT = 1
ADDR_CHECKSUM = 2
ADDR_ENABLED = 3
ADDR_THR_CU = 4
ADDR_THR_PB = 5
ADDR_RAID_CU = 6
ADDR_RAID_SI = 7
ADDR_RAID_RATIO = 8
ADDR_THR_FAR = 9
ADDR_THR_NEAR = 10
ADDR_HYST = 11
ADDR_RET_PCT = 12
ADDR_STANCE_FORCE = 14
ADDR_GENERATION = 15

BOUNDS = {
    "thr_cu": (0, 10000),
    "thr_pb": (0, 10000),
    "raid_cu": (0, 10000),
    "raid_si": (0, 10000),
    "raid_ratio": (1, 100),
    "thr_far": (1, 200),
    "thr_near": (1, 200),
    "hyst": (0, 3600),
    "ret_pct": (1, 100),
    "stance_force": (-1, 2),
}

DEFAULTS = {
    "thr_cu": 500,
    "thr_pb": 500,
    "raid_cu": 400,
    "raid_si": 200,
    "raid_ratio": 60,
    "thr_far": 40,
    "thr_near": 20,
    "hyst": 0,
    "ret_pct": 100,
    "stance_force": -1,
}


class ProtocolError(ValueError):
    pass


@dataclass
class ColonyConfig:
    thr_cu: int = 500
    thr_pb: int = 500
    raid_cu: int = 400
    raid_si: int = 200
    raid_ratio: int = 60
    thr_far: int = 40
    thr_near: int = 20
    hyst: int = 0
    ret_pct: int = 100
    stance_force: int = -1
    generation: int = 0

    def checksum(self) -> int:
        return (
            int(self.thr_cu)
            + int(self.thr_pb)
            + int(self.raid_cu)
            + int(self.raid_si)
            + int(self.raid_ratio)
            + int(self.thr_far)
            + int(self.thr_near)
            + int(self.ret_pct)
        )

    def validate(self) -> "ColonyConfig":
        data = asdict(self)
        for name, (lo, hi) in BOUNDS.items():
            val = int(data[name])
            if val < lo or val > hi:
                raise ProtocolError(f"{name}={val} hors bornes [{lo}, {hi}]")
        if self.stance_force not in (-1, 0, 1, 2):
            raise ProtocolError(f"stance_force={self.stance_force} invalide")
        if self.thr_near > self.thr_far:
            raise ProtocolError("thr_near doit être ≤ thr_far")
        return self

    def clamp(self) -> "ColonyConfig":
        data = asdict(self)
        for name, (lo, hi) in BOUNDS.items():
            if name == "stance_force":
                continue
            data[name] = max(lo, min(hi, int(data[name])))
        sf = int(data["stance_force"])
        data["stance_force"] = sf if sf in (-1, 0, 1, 2) else -1
        if data["thr_near"] > data["thr_far"]:
            data["thr_near"] = data["thr_far"]
        return ColonyConfig(**data)

    def to_memory(self, heartbeat: int, enabled: int = 1) -> dict[int, int]:
        self.validate()
        return {
            ADDR_VERSION: PROTOCOL_VERSION,
            ADDR_HEARTBEAT: int(heartbeat),
            ADDR_CHECKSUM: self.checksum(),
            ADDR_ENABLED: int(enabled),
            ADDR_THR_CU: int(self.thr_cu),
            ADDR_THR_PB: int(self.thr_pb),
            ADDR_RAID_CU: int(self.raid_cu),
            ADDR_RAID_SI: int(self.raid_si),
            ADDR_RAID_RATIO: int(self.raid_ratio),
            ADDR_THR_FAR: int(self.thr_far),
            ADDR_THR_NEAR: int(self.thr_near),
            ADDR_HYST: int(self.hyst),
            ADDR_RET_PCT: int(self.ret_pct),
            ADDR_STANCE_FORCE: int(self.stance_force),
            ADDR_GENERATION: int(self.generation),
        }

    def to_json(self) -> dict[str, Any]:
        d = asdict(self)
        d["checksum"] = self.checksum()
        d["version"] = PROTOCOL_VERSION
        return d

    @classmethod
    def from_mapping(cls, raw: dict[str, Any], *, clamp: bool = False) -> "ColonyConfig":
        known = {f.name for f in fields(cls)}
        kwargs = {k: int(v) for k, v in raw.items() if k in known}
        cfg = cls(**{**DEFAULTS, **kwargs})
        return cfg.clamp() if clamp else cfg.validate()

    @classmethod
    def from_memory(cls, mem: dict[int, float] | list[float], *, now: int | None = None) -> "ColonyConfig":
        def get(addr: int, default: int = 0) -> int:
            if isinstance(mem, dict):
                return int(mem.get(addr, default))
            if 0 <= addr < len(mem):
                return int(mem[addr])
            return default

        if get(ADDR_VERSION) != PROTOCOL_VERSION:
            raise ProtocolError("version cell2 absente ou différente de 3")
        if get(ADDR_ENABLED) != 1:
            raise ProtocolError("consignes inactives")
        if now is not None:
            age = int(now) - get(ADDR_HEARTBEAT)
            if age > HEARTBEAT_STALE_TICKS:
                raise ProtocolError(f"battement périmé ({age} ticks)")
        cfg = cls(
            thr_cu=get(ADDR_THR_CU, DEFAULTS["thr_cu"]),
            thr_pb=get(ADDR_THR_PB, DEFAULTS["thr_pb"]),
            raid_cu=get(ADDR_RAID_CU, DEFAULTS["raid_cu"]),
            raid_si=get(ADDR_RAID_SI, DEFAULTS["raid_si"]),
            raid_ratio=get(ADDR_RAID_RATIO, DEFAULTS["raid_ratio"]),
            thr_far=get(ADDR_THR_FAR, DEFAULTS["thr_far"]),
            thr_near=get(ADDR_THR_NEAR, DEFAULTS["thr_near"]),
            hyst=get(ADDR_HYST, DEFAULTS["hyst"]),
            ret_pct=get(ADDR_RET_PCT, DEFAULTS["ret_pct"]),
            stance_force=get(ADDR_STANCE_FORCE, DEFAULTS["stance_force"]),
            generation=get(ADDR_GENERATION, 0),
        ).validate()
        if get(ADDR_CHECKSUM) != cfg.checksum():
            raise ProtocolError("checksum invalide")
        return cfg


def count_mlog_instructions(source: str) -> int:
    """Compte approximatif des instructions compilées (hors commentaires, vides, libellés seuls)."""
    n = 0
    for raw in source.splitlines():
        line = raw.split("#", 1)[0].strip()
        if not line:
            continue
        if line.endswith(":") and " " not in line:
            continue
        n += 1
    return n


def validate_mlog_patch(source: str, limit: int = 1000) -> int:
    n = count_mlog_instructions(source)
    if n > limit:
        raise ProtocolError(f"patch mlog trop long : {n} instructions (limite {limit})")
    if n == 0:
        raise ProtocolError("patch mlog vide")
    return n


def generate_writer_mlog(cfg: ColonyConfig, heartbeat: str | int = "@tick") -> str:
    """Programme court pour le processeur écrivain lié à cell2."""
    cfg.validate()
    hb = heartbeat if isinstance(heartbeat, str) else str(int(heartbeat))
    pairs = [
        (ADDR_VERSION, str(PROTOCOL_VERSION)),
        (ADDR_ENABLED, "1"),
        (ADDR_THR_CU, str(int(cfg.thr_cu))),
        (ADDR_THR_PB, str(int(cfg.thr_pb))),
        (ADDR_RAID_CU, str(int(cfg.raid_cu))),
        (ADDR_RAID_SI, str(int(cfg.raid_si))),
        (ADDR_RAID_RATIO, str(int(cfg.raid_ratio))),
        (ADDR_THR_FAR, str(int(cfg.thr_far))),
        (ADDR_THR_NEAR, str(int(cfg.thr_near))),
        (ADDR_HYST, str(int(cfg.hyst))),
        (ADDR_RET_PCT, str(int(cfg.ret_pct))),
        (ADDR_STANCE_FORCE, str(int(cfg.stance_force))),
        (ADDR_GENERATION, str(int(cfg.generation))),
        (ADDR_CHECKSUM, str(cfg.checksum())),
        (ADDR_HEARTBEAT, hb),
    ]
    lines = [WRITER_MARK, "# genere par le superviseur — ne pas editer a la main"]
    for addr, val in pairs:
        lines.append(f"set v {val}")
        lines.append(f"write v cell2 {addr}")
    lines.append("end")
    source = "\n".join(lines) + "\n"
    validate_mlog_patch(source)
    return source
