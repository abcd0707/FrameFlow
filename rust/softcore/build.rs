use std::env;
use std::path::PathBuf;

fn main() {
    println!("cargo:rerun-if-env-changed=FFMPEG_LIB_DIR");
    let target_os = env::var("CARGO_CFG_TARGET_OS").unwrap_or_default();
    let dir = if let Ok(d) = env::var("FFMPEG_LIB_DIR") {
        PathBuf::from(d)
    } else if target_os == "android" {
        PathBuf::from(env::var("CARGO_MANIFEST_DIR").unwrap()).join("../ffmpeg-libs")
    } else {
        PathBuf::from("/tmp/ffmpeg-linux-hostlib")
    };
    println!("cargo:rustc-link-search=native={}", dir.display());
    if target_os != "android" {
        println!("cargo:rustc-link-search=native=/tmp/x265-hostlib");
    }
}
