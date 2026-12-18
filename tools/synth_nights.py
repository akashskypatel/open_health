#!/usr/bin/env python3
"""Generate SYNTHETIC additional nights into a copy of the exported Oura DB.

TEST DATA ONLY — every generated night is machine-made (clone-and-perturb of a real
template night); no real person's data is invented into new shapes beyond the template.
The real nights already in the DB are copied through byte-for-byte unchanged. The
output DB is for exercising data-gated UI paths the real export cannot reach:
breathing-disturbance buckets, sleep-health bands/trend (>=3 scored nights),
regularity, debt bands, contributor/coaching variety and gap-tolerance.

Usage:
  python tools/synth_nights.py \
      --seed apps/android/app/src/liteDebug/assets/oura.db \
      --out  local/oura-seed-synth.db

How it works (schema facts pinned from crates/oura-summary):
  * The core reads `events` rows with decoded_json NOT NULL as (ds, tag, json, cu)
    and dispatches on the TAG byte (sleep_period_information_2 = tag 106 / 0x6a,
    bedtime_period = 118, sleep_acm_period = 114, sleep_temp_event = 117, ...).
  * The ring clock (RingClock::from_events) is fit from the (ds, cu) pairs themselves:
    ds advances at 10 ticks per wall second. Shifting every row of a night by the
    same (Δticks, Δsec) preserves the fit slope exactly, so cloned nights resolve to
    real calendar dates without fabricating time_sync/anchor rows. A per-night
    bedtime offset δ moves the calendar placement while leaving the slope at 10.
  * Nights come from bedtime_period markers + sleep_support continuity; cloned rows
    carry their markers (ds fields inside decoded_json shifted too).
"""

import argparse
import json
import random
import shutil
import sqlite3
import sys

# Tags consumed by the summary core (oura_protocol::events::event_name).
T_STATE_CHANGE, T_MOTION, T_TEMP, T_SLEEP_ACM, T_SLEEP_TEMP, T_BEDTIME = 69, 71, 70, 114, 117, 118
T_HRV, T_IBI, T_SPO2, T_WEAR, T_ACTIVITY = 93, 96, 139, 83, 80
T_MOTION_PERIOD, T_TEMP_PERIOD = 107, 105
T_STEP1, T_STEP2, T_GQI, T_BREATH = 126, 127, 97, 106
SKIP_TAGS = {97, 25, 24, 64, 65, 66, 67, 68, 133}  # debug/ble/scan/ring/time plumbing (incl. rtc_beacon anchors)
TICKS_PER_SEC = 10

# Per-night profiles: (acm_mult, temp_off, hr_off, breath_profile, motion_mult)
PROFILES = [
    ("good",      0.55, -0.10, -4, "clean",      1.0),
    ("bad",       3.10, +0.25, +7, "occasional", 2.2),
    ("steady",    0.90, +0.00, +0, "clean",      1.0),
    ("rough",     1.80, +0.15, +4, "frequent",   1.6),
    ("mixed",     1.20, +0.05, +2, "occasional", 1.2),
    ("short_gap", 1.00, +0.00, -2, "clean",      1.0),
]
# Bedtime variation in seconds (moves the wall-clock start, slope stays 10 ticks/s).
BEDTIME_OFFSET = [0, -1800, +1500, +3300, -3000, +900]
# Night length shortening for the gap night: drop the middle 25% of events (ds window).
GAP_NIGHT = "short_gap"

NAME_OF_TAG = {
    T_STATE_CHANGE: "state_change", T_MOTION: "motion_event", T_TEMP: "temp_event",
    T_SLEEP_ACM: "sleep_acm_period", T_SLEEP_TEMP: "sleep_temp_event", T_BEDTIME: "bedtime_period",
    T_HRV: "hrv_event", T_IBI: "ibi_and_amplitude_event", T_SPO2: "spo2_r_pi_event",
    T_WEAR: "wear_event", T_ACTIVITY: "activity_information", T_MOTION_PERIOD: "motion_period",
    T_TEMP_PERIOD: "temp_period", T_STEP1: "real_step_event_feature_1", T_STEP2: "real_step_event_feature_2",
    T_BREATH: "sleep_period_information_2",
}


def jitter_arr(vals, mult, rng, off=0.0, rel=0.08, floor=None, ceil=None):
    out = []
    for v in vals:
        x = v * mult * (1.0 + rng.uniform(-rel, rel)) + off
        if floor is not None:
            x = max(floor, x)
        if ceil is not None:
            x = min(ceil, x)
        out.append(round(x, 4))
    return out


def perturb(tag, jstr, prof, rng, delta_ticks):
    """Return new decoded_json for one event under profile `prof`, or None to drop."""
    acm_mult, temp_off, hr_off, breath, motion_mult = prof
    try:
        v = json.loads(jstr)
    except (TypeError, ValueError):
        return jstr
    if tag == T_BEDTIME:
        # The night window lives INSIDE the decoded json (bedtime_start_ds/end_ds, in
        # ds ticks) — the row-level ring_timestamp alone is not what the core reads.
        # Failing to shift these leaves cloned beds at the real window (they merge
        # with it and vanish).
        for k in ("bedtime_start_ds", "bedtime_end_ds"):
            if k in v:
                v[k] = int(v[k]) + delta_ticks
        if "duration_hours" in v:
            v["duration_hours"] = round(max(4.0, float(v["duration_hours"]) + rng.uniform(-0.4, 0.4)), 2)
        return json.dumps(v)
    if tag == T_SLEEP_ACM:
        if breath == "high_motion":
            v["acm_mad"] = jitter_arr(v.get("acm_mad", []), 3.0, rng, floor=0.0)
        else:
            v["acm_mad"] = jitter_arr(v.get("acm_mad", []), acm_mult, rng, floor=0.0)
        return json.dumps(v)
    if tag in (T_SLEEP_TEMP, T_TEMP):
        for k in ("temps_c", "temp_c"):
            if k in v and isinstance(v[k], list):
                v[k] = jitter_arr(v[k], 1.0, rng, off=temp_off, rel=0.01)
        return json.dumps(v)
    if tag in (T_IBI, T_GQI):
        for k in ("hr_bpm", "rr", "ibi"):
            if k in v and isinstance(v[k], list):
                if k == "hr_bpm":
                    v[k] = jitter_arr(v[k], 1.0, rng, off=hr_off, rel=0.02, floor=30.0, ceil=200.0)
        return json.dumps(v)
    if tag == T_SPO2:
        for k in ("r", "spo2"):
            if k in v and isinstance(v[k], (int, float)):
                v[k] = max(85.0, min(99.0, v[k] + rng.uniform(-0.6, 0.6)))
        return json.dumps(v)
    if tag in (T_MOTION, T_MOTION_PERIOD):
        for k in ("acm", "motion", "value"):
            if k in v and isinstance(v[k], (int, float)):
                v[k] = v[k] * motion_mult
        if motion_mult > 2.0 and rng.random() < 0.35:
            return None  # the "bad" night loses some motion coverage
        return json.dumps(v)
    return json.dumps(v)


def breath_series(profile, rng):
    """A night of per-window breath rates (bpm) matching the disturbance profile."""
    med = rng.uniform(13.8, 16.4)
    n = rng.randrange(90, 130)
    vals = [round(rng.gauss(med, 0.8), 1) for _ in range(n)]
    frac = {"clean": 0.0, "occasional": 0.13, "frequent": 0.33}[profile]
    k = int(n * frac)
    for i in rng.sample(range(n), k):
        vals[i] = round(med + (1 if rng.random() < 0.5 else -1) * rng.uniform(4.0, 7.5), 1)
    return [x for x in vals if 4.0 <= x <= 40.0]


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--seed", required=True, help="input real export db (left untouched)")
    ap.add_argument("--out", required=True, help="output db (created as seed + synthetic nights)")
    ap.add_argument("--nights", type=int, default=len(PROFILES))
    ap.add_argument("--rng", type=int, default=7)
    a = ap.parse_args()
    if a.nights > len(PROFILES):
        sys.exit(f"only {len(PROFILES)} profiles exist")
    rng = random.Random(a.rng)

    shutil.copyfile(a.seed, a.out)
    con = sqlite3.connect(a.out)
    cur = con.cursor()

    ev = cur.execute(
        "select serial, tag, name, ring_timestamp, body, decoded_json, captured_unix "
        "from events where decoded_json is not null order by ring_timestamp").fetchall()
    if not ev:
        sys.exit("no decoded events in seed")

    # Night windows come from the core's own markers: bedtime_period (tag 118) decoded
    # windows. Template = the longest real night's window ± a day of context.
    beds = []
    for (j,) in cur.execute(
            "select decoded_json from events where tag = 118 and decoded_json is not null"):
        try:
            v = json.loads(j)
            s, e = int(v["bedtime_start_ds"]), int(v["bedtime_end_ds"])
            if e > s:
                beds.append((s, e))
        except (TypeError, ValueError, KeyError):
            continue
    if not beds:
        sys.exit("no bedtime_period windows in seed")
    t0, t1 = max(beds, key=lambda b: b[1] - b[0])
    lo, hi = t0 - 2 * 3600 * TICKS_PER_SEC, t1 + 3 * 3600 * TICKS_PER_SEC
    template = [r for r in ev if lo <= r[3] <= hi]
    if not template:
        sys.exit("template window empty")
    # Continuous ACm cadence replaces the template's sparse sleep_acm_period rows:
    # score + debt need complete_staging (ZERO unclassified epochs), and real nights
    # carry multi-hour measurement holes that survive naive cloning. The cadence spans
    # the template's own acm ds-range; bed markers are rewritten to that range.
    acm = [r for r in template if r[1] == T_SLEEP_ACM]
    core0, core1 = min(r[3] for r in acm), max(r[3] for r in acm)
    cu_core0 = min(r[6] for r in acm if r[3] <= core0 + 600)
    acm_vectors = [json.loads(r[5]).get("acm_mad", []) for r in acm]
    acm_vectors = [v for v in acm_vectors if len(v) == 6]
    acm_mean = [sum(v[i] for v in acm_vectors) / len(acm_vectors) for i in range(6)]
    acm_spread = [
        max((abs(v[i] - acm_mean[i]) for v in acm_vectors), default=1.0) for i in range(6)
    ]
    last_cu = max(r[6] for r in ev)
    print(f"bedtime windows: {beds}")
    print(f"template: {len(template)} events in ds [{lo}, {hi}]  acm core [{core0}, {core1}]  "
          f"last_cu={last_cu}")

    inserted = 0
    for i in range(a.nights):
        name = PROFILES[i][0]
        prof = PROFILES[i]
        # Spread synthetic nights backward through history (keeps real nights as the
        # most recent data: Today stays real, insights stay driven by the live export).
        # Close enough that ≥5 complete nights land inside the rolling 14-day debt
        # window. Ring ds goes negative — pure linear-clock arithmetic.
        days = -(2 + 2 * i)
        delta_sec = days * 86400 + BEDTIME_OFFSET[i]
        # ds and cu shift by the SAME wall offset (ticks = sec*10): the clone's own
        # (ds,cu) pairs then fit the exact 10-ticks/s slope the clock expects, and δ
        # moves the whole night's wall placement (capture ordering included).
        delta_ticks = delta_sec * TICKS_PER_SEC
        # The store view `events_with_anchors` re-materializes every phone_anchors row
        # as a time_sync event. Clone those per night so the synthetic epochs are
        # anchored (ds' <-> unix' pairs, same slope) and date via Anchor, not fallback.
        cur.execute(
            "insert into phone_anchors (serial, ring_timestamp, unix_time, captured_unix) "
            "select serial, ring_timestamp + ?, unix_time + ?, captured_unix + ? from phone_anchors",
            (delta_ticks, delta_sec, delta_sec))
        # Gap night: blank the middle 25% of the scored core (cadence + surrounding
        # events) to exercise the unclassified-gap path on purpose.
        g0 = core0 + int((core1 - core0) * 0.375)
        g1 = core0 + int((core1 - core0) * 0.625)
        for (serial, tag, nm, ds, body, jstr, cu) in template:
            if tag in SKIP_TAGS or tag == T_BREATH:
                continue
            if tag in (T_BEDTIME, T_SLEEP_ACM):
                continue  # both regenerated below: tight marker + continuous cadence
            if name == GAP_NIGHT and g0 <= ds <= g1:
                continue
            nj = perturb(tag, jstr, prof[1:], rng, delta_ticks)
            if nj is None:
                continue
            cur.execute(
                "insert into events (serial, tag, name, ring_timestamp, body, decoded_json, captured_unix) "
                "values (?,?,?,?,?,?,?)",
                (serial, tag, nm, ds + delta_ticks, body, nj, cu + delta_sec))
            inserted += 1
        # Bed marker covers exactly the scored core, so there are no unclassified edge
        # gaps at the window boundaries.
        cur.execute(
            "insert into events (serial, tag, name, ring_timestamp, body, decoded_json, captured_unix) "
            "values (?,?,?,?,?,?,?)",
            (template[0][0], T_BEDTIME, "bedtime_period", core1 + delta_ticks, b"",
             json.dumps({"bedtime_start_ds": core0 + delta_ticks,
                         "bedtime_end_ds": core1 + delta_ticks,
                         "duration_hours": round((core1 - core0) / 36_000.0, 2)}),
             cu_core0 + delta_sec + int((core1 - core0) / TICKS_PER_SEC)))
        inserted += 1
        # Continuous 30-second ACm cadence over the core: a fully classifiable night is
        # what score + debt need (complete_staging). Features are per-channel gaussians
        # matched to the template's own acm_mad distributions, scaled by the profile.
        acm_mult = prof[1]
        k = 0
        while core0 + k * 300 <= core1:
            ds = core0 + k * 300
            if not (name == GAP_NIGHT and g0 <= ds <= g1):
                feats = [
                    max(0.0, rng.gauss(acm_mean[i] * acm_mult, acm_spread[i] * max(1.0, acm_mult)))
                    for i in range(6)
                ]
                cur.execute(
                    "insert into events (serial, tag, name, ring_timestamp, body, decoded_json, captured_unix) "
                    "values (?,?,?,?,?,?,?)",
                    (template[0][0], T_SLEEP_ACM, "sleep_acm_period", ds + delta_ticks, b"",
                     json.dumps({"acm_mad": [round(f, 4) for f in feats]}),
                     cu_core0 + delta_sec + k * 30))
                inserted += 1
            k += 1
        # Inject breath windows across the scored core.
        c0, c1 = core0, core1
        cu0 = cu_core0
        vals = breath_series(prof[4], rng)
        for k, rr in enumerate(vals):
            frac = (k + 0.5) / max(1, len(vals))
            ds = c0 + delta_ticks + int((c1 - c0) * frac)
            cu = cu0 + delta_sec + int((c1 - c0) / TICKS_PER_SEC * frac)
            cur.execute(
                "insert into events (serial, tag, name, ring_timestamp, body, decoded_json, captured_unix) "
                "values (?,?,?,?,?,?,?)",
                (template[0][0], T_BREATH, "sleep_period_information_2", ds, b"",
                 json.dumps({"breath": rr, "sleep_state": 1}), cu))
            inserted += 1
        print(f"night {i+1} [{name}] dsec={delta_sec} dticks={delta_ticks} breath={prof[4]}")

    con.commit()
    total = cur.execute("select count(*) from events").fetchone()[0]
    print(f"inserted {inserted} events; events now {total}")
    con.close()


if __name__ == "__main__":
    main()
