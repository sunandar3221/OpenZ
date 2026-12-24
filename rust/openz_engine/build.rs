fn main() {
    if std::env::var("CARGO_CFG_TARGET_OS").as_deref() == Ok("android") {
        let out_dir = std::env::var("OUT_DIR").unwrap();
        let lib_path = std::path::Path::new(&out_dir).join("libpthread.a");
        // Empty GNU ar archive so -lpthread from unrar_sys resolves cleanly on Android (Bionic has pthread in libc).
        std::fs::write(&lib_path, b"!<arch>\n").unwrap();
        println!("cargo:rustc-link-search=native={out_dir}");
        // Statically link libc++ and libc++abi so unrar_sys C++ RTTI/exception symbols
        // (e.g. _ZTISt12length_error) are resolved inside libopenz_engine.so.
        println!("cargo:rustc-link-lib=static=c++_static");
        println!("cargo:rustc-link-lib=static=c++abi");
    }
}
