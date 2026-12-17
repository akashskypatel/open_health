//! Throwaway diagnostic: run the model-free summary (what the Lite app renders) against
//! a DB and report whether nights carry sleep staging. Set OURA_DB to the .db path.
use oura_summary::{build_summary, NoModelRunner};
use std::path::Path;

fn main() {
    let path = std::env::var("OURA_DB").expect("set OURA_DB to a .db path");
    let v = match build_summary(Path::new(&path), 0, &NoModelRunner) {
        Ok(v) => v,
        Err(e) => {
            println!("build_summary failed: {e}");
            return;
        }
    };

    if let Some(err) = v.get("error").and_then(|e| e.as_str()) {
        println!("summary error: {err}");
    }

    println!("top-level keys:");
    if let Some(obj) = v.as_object() {
        for k in obj.keys() {
            print!(" {k}");
        }
        println!();
    }

    let nights = v.get("nights").and_then(|n| n.as_array());
    match nights {
        None => println!("\nno 'nights' array in the summary"),
        Some(ns) => {
            println!("\n{} night(s):", ns.len());
            for (i, n) in ns.iter().enumerate() {
                let date = n.get("date").and_then(|d| d.as_str()).unwrap_or("?");
                let start = n.get("start").and_then(|d| d.as_str()).unwrap_or("?");
                let end = n.get("end").and_then(|d| d.as_str()).unwrap_or("?");
                let inbed = n.get("in_bed_h").and_then(|d| d.as_f64());
                let sf = n
                    .get("stages_full")
                    .and_then(|s| s.as_array())
                    .map(|a| a.len())
                    .unwrap_or(0);
                let st = n
                    .get("stages")
                    .and_then(|s| s.as_array())
                    .map(|a| a.len())
                    .unwrap_or(0);
                let score = n
                    .get("sleep_score")
                    .and_then(|s| s.get("score"))
                    .and_then(|s| s.as_f64());
                let deep = n.get("deep_pct").and_then(|d| d.as_f64());
                let light = n.get("light_pct").and_then(|d| d.as_f64());
                let rem = n.get("rem_pct").and_then(|d| d.as_f64());
                let wake = n.get("wake_pct").and_then(|d| d.as_f64());
                let eff = n.get("efficiency").and_then(|d| d.as_f64());
                let restless = n.get("restless_s").and_then(|d| d.as_i64());
                println!(
                    "  [{i}] {start} -> {end} date={date} in_bed_h={inbed:?} \
stages_full={sf} stages={st} score={score:?} \
deep={deep:?}% light={light:?}% rem={rem:?}% wake={wake:?}% eff={eff:?} restless_s={restless:?}"
                );
            }
        }
    }
}