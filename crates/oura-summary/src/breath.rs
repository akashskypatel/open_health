//! Exploratory breathing-disturbance detection over the ring's own per-window
//! breathing estimate (`sleep_period_information_2.breath`, sleep windows only).
//!
//! The signal is coarse — one number per sleep window, not a per-breath series — so
//! this module treats it as such: flag windows that deviate from the night's median
//! by a documented margin, bucket the night by the disturbed-window fraction, and let
//! clients label the result experimental. This is NOT apnoea detection and must never
//! be presented as a medical signal.

use serde_json::{json, Value};

/// A window is disturbed when its breath rate deviates from the night's median by more
/// than `max(MIN_DEVIATION_BPM, RELATIVE_DEVIATION × median)`. 3 bpm is roughly the
/// ring's own window-to-window estimate noise at normal rates; 20% is a respiratory
/// drive change that means something physiologically. Whichever is larger wins, so a
/// quiet night (median ≈ 10) is not flagged by 2 bpm wobble and a fast night
/// (median ≈ 20) is not flagged by 4 bpm wobble.
const MIN_DEVIATION_BPM: f64 = 3.0;
const RELATIVE_DEVIATION: f64 = 0.20;

/// Buckets on the disturbed-window fraction. Judgement thresholds, documented as
/// such rather than cited: under one window in seven is "few", under one in three is
/// "occasional", beyond that the night is dominated by disturbed windows.
const FEW_FRACTION: f64 = 1.0 / 7.0;
const OCCASIONAL_FRACTION: f64 = 1.0 / 3.0;

/// Classify one night's breath windows. `None` when there are no windows at all.
pub fn classify(breath: &[f64]) -> Option<Value> {
    if breath.is_empty() {
        return None;
    }
    let mut sorted = breath.to_vec();
    sorted.sort_by(f64::total_cmp);
    let mid = sorted.len() / 2;
    let median = if sorted.len() % 2 == 0 {
        (sorted[mid - 1] + sorted[mid]) / 2.0
    } else {
        sorted[mid]
    };
    let threshold = MIN_DEVIATION_BPM.max(RELATIVE_DEVIATION * median.abs());
    let disturbed = breath.iter().copied().filter(|b| (b - median).abs() > threshold).count();
    let total = breath.len();
    let fraction = disturbed as f64 / total as f64;
    let level = if disturbed == 0 {
        "none"
    } else if fraction < FEW_FRACTION {
        "few"
    } else if fraction < OCCASIONAL_FRACTION {
        "occasional"
    } else {
        "frequent"
    };
    Some(json!({
        "level": level,
        "disturbed": disturbed,
        "total": total,
        "median_bpm": (median * 10.0).round() / 10.0,
        "threshold_bpm": (threshold * 10.0).round() / 10.0,
    }))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn empty_input_has_no_classification() {
        assert!(classify(&[]).is_none());
    }

    #[test]
    fn a_steady_night_is_none() {
        let out = classify(&[15.0, 15.5, 14.5, 15.0, 16.0]).unwrap();
        assert_eq!(out["level"], "none");
        assert_eq!(out["disturbed"], 0);
        assert_eq!(out["total"], 5);
    }

    #[test]
    fn one_wild_window_in_many_is_few() {
        let mut breath: Vec<f64> = (0..20).map(|_| 15.0).collect();
        breath[7] = 25.0; // 10 bpm off the median, 1 of 20 ≈ 0.05 < 1/7
        let out = classify(&breath).unwrap();
        assert_eq!(out["level"], "few");
        assert_eq!(out["disturbed"], 1);
    }

    #[test]
    fn a_modest_share_is_occasional() {
        // 16 windows, median 15, threshold 3 bpm: 3 wild → 3/16 ≈ 0.19 ∈ [1/7, 1/3)
        let mut breath: Vec<f64> = (0..13).map(|_| 15.0).collect();
        breath.extend([9.0, 21.0, 9.0]);
        let out = classify(&breath).unwrap();
        assert_eq!(out["level"], "occasional");
        assert_eq!(out["disturbed"], 3);
    }

    #[test]
    fn a_dominated_night_is_frequent() {
        // 16 windows, 6 wild → 0.375 ≥ 1/3
        let mut breath: Vec<f64> = (0..10).map(|_| 15.0).collect();
        breath.extend([9.0, 9.0, 21.0, 21.0, 9.0, 21.0]);
        let out = classify(&breath).unwrap();
        assert_eq!(out["level"], "frequent");
        assert_eq!(out["disturbed"], 6);
    }

    #[test]
    fn small_wobble_on_a_quiet_night_stays_none() {
        // median 10 → threshold max(3, 2) = 3; a 2.5 bpm wobble must not flag
        let breath = [10.0, 12.5, 7.5, 10.0, 12.0, 8.0];
        let out = classify(&breath).unwrap();
        assert_eq!(out["level"], "none");
    }
}