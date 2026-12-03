use std::env;
use std::path::PathBuf;
use std::process::Command;

fn main() {
    println!("cargo::rustc-check-cfg=cfg(tprt_c_ops)");
    println!("cargo:rerun-if-changed=csrc/tprt_ops.c");

    let out_dir = PathBuf::from(env::var("OUT_DIR").expect("OUT_DIR missing"));
    let target = env::var("TARGET").unwrap_or_default();
    let cc = env::var("CC").ok().unwrap_or_else(|| {
        if target.contains("windows-gnu") {
            "gcc".to_string()
        } else {
            "cc".to_string()
        }
    });
    let ar = env::var("AR").ok().unwrap_or_else(|| "ar".to_string());

    let obj_path = out_dir.join("tprt_ops.o");
    let lib_path = out_dir.join("libtprt_ops.a");

    let mut cc_cmd = Command::new(&cc);
    cc_cmd.args([
        "-O3",
        "-c",
        "csrc/tprt_ops.c",
        "-o",
        obj_path.to_str().expect("invalid obj path"),
    ]);
    if !target.contains("windows") {
        cc_cmd.arg("-fPIC");
    }

    let cc_ok = cc_cmd
        .status()
        .map(|s| s.success())
        .unwrap_or(false);

    if !cc_ok {
        println!("cargo:warning=C compiler '{}' unavailable or failed; building Rust scalar kernels only", cc);
        return;
    }

    let ar_ok = Command::new(&ar)
        .args([
            "rcs",
            lib_path.to_str().expect("invalid lib path"),
            obj_path.to_str().expect("invalid obj path"),
        ])
        .status()
        .map(|s| s.success())
        .unwrap_or(false);

    if ar_ok {
        println!("cargo:rustc-cfg=tprt_c_ops");
        println!("cargo:rustc-link-search=native={}", out_dir.display());
        println!("cargo:rustc-link-lib=static=tprt_ops");
    } else {
        println!("cargo:warning=Archiver '{}' failed; building Rust scalar kernels only", ar);
    }
}
