use super::{Demographics, Night};
use oura_analysis::ported::sleepstaging::{events, pipeline};
use serde_json::{json, Value};

pub(super) fn classify(
    night: &Night,
    records: &[(i64, u8, String, i64)],
    unix_s: &dyn Fn(i64, i64) -> f64,
    profile: &Demographics,
) -> Option<Value> {
    if night.staging_indices.is_empty() {
        return None;
    }
    let rows: Vec<_> = night.staging_indices.iter().map(|&i| records[i].clone()).collect();
    let input = events::collect(
        &rows,
        unix_s,
        night.start_ds,
        night.end_ds,
        night.captured_unix,
        events::profile_scalars(profile.age, profile.height_m, profile.weight_kg, profile.sex),
    ).ok()?;
    let (acm_ts, acm): (Vec<_>, Vec<_>) = input.acm.into_iter().unzip();
    let (temp_ts, temp): (Vec<_>, Vec<_>) = input.temp.into_iter().unzip();
    let (beat_ts, beats): (Vec<_>, Vec<_>) = input.beats.into_iter()
        .map(|(time, ibi, amp, valid)| (time, [ibi, amp, valid])).unzip();
    let result = pipeline::stage_night_default(&pipeline::Inputs {
        acm_values: &acm,
        acm_timestamps: &acm_ts,
        ibi_values: &beats,
        ibi_timestamps: &beat_ts,
        temp_values: &temp,
        temp_timestamps: &temp_ts,
        scalars: input.scalars,
        bedtime: [input.start_ms, input.end_ms],
    }, true, true).ok()?;
    let stages: Vec<i64> = (0..result.stages.rows).map(|i| {
        let code = result.stages.at(i, 0) as i64;
        if (1..=4).contains(&code) && (1..=4).all(|j| result.stages.at(i, j).is_finite()) {
            code
        } else {
            0
        }
    }).collect();
    let known = stages.iter().filter(|&&s| s != 0).count();
    if known == 0 {
        return None;
    }
    let pct = |code| stages.iter().filter(|&&s| s == code).count() as f64 * 100.0 / known as f64;
    Some(json!({
        "source": "bundled",
        "stages": stages,
        "stages_t0_unix": *result.timestamps_ms.first()? as f64 / 1000.0,
        "deep_pct": pct(1),
        "light_pct": pct(2),
        "rem_pct": pct(3),
        "wake_pct": pct(4),
        "efficiency_pct": 100.0 - pct(4),
    }))
}

pub(super) fn restless_seconds(stages: &[i64], first_ds: i64, motion: &[(i64, f64)]) -> Option<u64> {
    if motion.is_empty() || !stages.iter().any(|c| (1..=3).contains(c)) {
        return None;
    }
    let mut seconds = vec![0u64; stages.len()];
    for &(ds, duration) in motion {
        if ds < first_ds || !duration.is_finite() || duration < 0.0 {
            continue;
        }
        let index = ((ds - first_ds) / 300) as usize;
        if matches!(stages.get(index), Some(1..=3)) {
            seconds[index] = (seconds[index] + duration.min(30.0).round() as u64).min(30);
        }
    }
    Some(seconds.iter().sum())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn movement_counts_only_inside_scored_sleep() {
        let stages = [0, 4, 2, 1, 3];
        let motion = [(10, 20.), (310, 5.), (610, 7.), (910, 2.), (1210, 3.), (1600, 8.)];
        assert_eq!(restless_seconds(&stages, 10, &motion), Some(12));
        assert_eq!(restless_seconds(&stages, 10, &[]), None);
        assert_eq!(restless_seconds(&stages, 10, &[(610, 0.)]), Some(0));
        assert_eq!(restless_seconds(&stages, 10, &[(610, 18.), (700, 19.)]), Some(30));
    }
}
