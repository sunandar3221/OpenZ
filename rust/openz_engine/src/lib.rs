mod error;
mod model;
mod rar_engine;
mod sevenz_engine;
mod tar_engine;
mod zip_engine;

use crate::error::{EngineError, EngineResult};
use crate::model::{
    encode_nodes, encode_strings, ArchiveFormat, ConflictAction, ProgressReporter,
};
use jni::objects::{JBooleanArray, JByteArray, JClass, JObject, JObjectArray, JString, JValue};
use jni::sys::{jboolean, jint, JNI_FALSE, JNI_TRUE};
use jni::JNIEnv;
use std::panic::{catch_unwind, AssertUnwindSafe};
use std::path::{Path, PathBuf};

struct JniProgress<'a, 'local> {
    env: &'a mut JNIEnv<'local>,
    callback: &'a JObject<'local>,
}

impl<'a, 'local> ProgressReporter for JniProgress<'a, 'local> {
    fn on_progress(&mut self, detail: &str, current: i32, total: i32) {
        if self.callback.is_null() {
            return;
        }
        let cb = self.callback;
        let _ = self.env.with_local_frame(8, |env| -> jni::errors::Result<()> {
            if let Ok(jdetail) = env.new_string(detail) {
                let _ = env.call_method(
                    cb,
                    "onProgress",
                    "(Ljava/lang/String;II)V",
                    &[
                        JValue::Object(&jdetail),
                        JValue::Int(current),
                        JValue::Int(total),
                    ],
                );
                if env.exception_check().unwrap_or(false) {
                    let _ = env.exception_clear();
                }
            }
            Ok(())
        });
    }

    fn is_cancelled(&mut self) -> bool {
        if self.callback.is_null() {
            return false;
        }
        let cb = self.callback;
        self.env
            .with_local_frame(4, |env| -> jni::errors::Result<bool> {
                let res = env
                    .call_method(cb, "isCancelled", "()Z", &[])
                    .and_then(|v| v.z())
                    .unwrap_or(false);
                if env.exception_check().unwrap_or(false) {
                    let _ = env.exception_clear();
                    return Ok(false);
                }
                Ok(res)
            })
            .unwrap_or(false)
    }

    fn on_conflict(&mut self, name: &str, is_dir: bool) -> ConflictAction {
        if self.callback.is_null() {
            return ConflictAction::Overwrite;
        }
        let cb = self.callback;
        let code = self
            .env
            .with_local_frame(8, |env| -> jni::errors::Result<i32> {
                let jname = env.new_string(name)?;
                let res = env
                    .call_method(
                        cb,
                        "onConflict",
                        "(Ljava/lang/String;Z)I",
                        &[
                            JValue::Object(&jname),
                            JValue::Bool(if is_dir { JNI_TRUE } else { JNI_FALSE }),
                        ],
                    )
                    .and_then(|v| v.i())
                    .unwrap_or(0);
                if env.exception_check().unwrap_or(false) {
                    let _ = env.exception_clear();
                    return Ok(0);
                }
                Ok(res)
            })
            .unwrap_or(0);
        match code {
            0 => ConflictAction::Overwrite,
            1 => ConflictAction::Skip,
            2 => ConflictAction::KeepBoth,
            3 => ConflictAction::Cancel,
            _ => ConflictAction::Overwrite,
        }
    }
}

fn get_string(env: &mut JNIEnv, s: &JString) -> EngineResult<String> {
    if s.is_null() {
        return Ok(String::new());
    }
    env.get_string(s)
        .map(|js| js.into())
        .map_err(|e| EngineError::Other(e.to_string()))
}

fn get_opt_string(env: &mut JNIEnv, s: &JString) -> EngineResult<Option<String>> {
    if s.is_null() {
        return Ok(None);
    }
    let val = get_string(env, s)?;
    if val.is_empty() {
        Ok(None)
    } else {
        Ok(Some(val))
    }
}

fn get_string_array(env: &mut JNIEnv, arr: &JObjectArray) -> EngineResult<Vec<String>> {
    if arr.is_null() {
        return Ok(Vec::new());
    }
    let len = env
        .get_array_length(arr)
        .map_err(|e| EngineError::Other(e.to_string()))?;
    let mut out = Vec::with_capacity(len as usize);
    for i in 0..len {
        let s = env
            .with_local_frame(4, |env| -> Result<String, jni::errors::Error> {
                let obj = env.get_object_array_element(arr, i)?;
                if obj.is_null() {
                    return Ok(String::new());
                }
                let jstr = JString::from(obj);
                let val: String = env.get_string(&jstr)?.into();
                Ok(val)
            })
            .map_err(|e| EngineError::Other(e.to_string()))?;
        out.push(s);
    }
    Ok(out)
}

fn get_bool_array(env: &mut JNIEnv, arr: &JBooleanArray) -> EngineResult<Vec<bool>> {
    if arr.is_null() {
        return Ok(Vec::new());
    }
    let len = env
        .get_array_length(arr)
        .map_err(|e| EngineError::Other(e.to_string()))? as usize;
    let mut buf = vec![0u8; len];
    env.get_boolean_array_region(arr, 0, &mut buf)
        .map_err(|e| EngineError::Other(e.to_string()))?;
    Ok(buf.into_iter().map(|b| b != 0).collect())
}

fn throw_engine_error(env: &mut JNIEnv, err: EngineError) {
    let (class_name, message) = match err {
        EngineError::PasswordRequired => (
            "org/openz/core/archive/PasswordRequiredException",
            "Password required".to_string(),
        ),
        EngineError::WrongPassword => (
            "org/openz/core/archive/WrongPasswordException",
            "Wrong password".to_string(),
        ),
        EngineError::UnsupportedEncryption(m) => (
            "org/openz/core/archive/UnsupportedEncryptionException",
            m,
        ),
        EngineError::UnsupportedFormat(m) => ("java/lang/IllegalArgumentException", m),
        EngineError::UnsafePath(m) => ("java/lang/IllegalStateException", m),
        EngineError::Io(e) => ("java/io/IOException", e.to_string()),
        EngineError::Other(m) => ("java/lang/RuntimeException", m),
    };
    let _ = env.throw_new(class_name, message);
}

#[no_mangle]
pub extern "system" fn Java_org_openz_core_archive_RustArchiveEngine_isRar5(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
) -> jboolean {
    let res = catch_unwind(AssertUnwindSafe(|| -> EngineResult<bool> {
        let p = get_string(&mut env, &path)?;
        Ok(rar_engine::is_rar5(Path::new(&p)))
    }));
    match res {
        Ok(Ok(true)) => JNI_TRUE,
        _ => JNI_FALSE,
    }
}

#[no_mangle]
pub extern "system" fn Java_org_openz_core_archive_RustArchiveEngine_isEncrypted(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
    format: JString,
) -> jboolean {
    let res = catch_unwind(AssertUnwindSafe(|| -> EngineResult<bool> {
        let p = get_string(&mut env, &path)?;
        let f = ArchiveFormat::parse(&get_string(&mut env, &format)?)?;
        let enc = match f {
            ArchiveFormat::Zip => zip_engine::is_encrypted(Path::new(&p)),
            ArchiveFormat::SevenZip => sevenz_engine::is_encrypted(Path::new(&p)),
            ArchiveFormat::Rar => rar_engine::is_encrypted(Path::new(&p)),
            _ => false,
        };
        Ok(enc)
    }));
    match res {
        Ok(Ok(true)) => JNI_TRUE,
        _ => JNI_FALSE,
    }
}

#[no_mangle]
pub extern "system" fn Java_org_openz_core_archive_RustArchiveEngine_list<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    path: JString<'local>,
    format: JString<'local>,
    password: JString<'local>,
    callback: JObject<'local>,
) -> JByteArray<'local> {
    let res = catch_unwind(AssertUnwindSafe(|| -> EngineResult<Vec<u8>> {
        let p = get_string(&mut env, &path)?;
        let f = ArchiveFormat::parse(&get_string(&mut env, &format)?)?;
        let pw = get_opt_string(&mut env, &password)?;
        let mut progress = JniProgress {
            env: &mut env,
            callback: &callback,
        };
        let nodes = match f {
            ArchiveFormat::Zip => zip_engine::list(Path::new(&p))?,
            ArchiveFormat::SevenZip => sevenz_engine::list(Path::new(&p), pw.as_deref(), &mut progress)?,
            ArchiveFormat::Rar => rar_engine::list(Path::new(&p), pw.as_deref())?,
            other => tar_engine::list(Path::new(&p), other, &mut progress)?,
        };
        Ok(encode_nodes(&nodes))
    }));
    match res {
        Ok(Ok(bytes)) => env.byte_array_from_slice(&bytes).unwrap_or_default(),
        Ok(Err(err)) => {
            throw_engine_error(&mut env, err);
            JByteArray::default()
        }
        Err(_) => {
            throw_engine_error(&mut env, EngineError::Other("Native panic in list".to_string()));
            JByteArray::default()
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_org_openz_core_archive_RustArchiveEngine_extract<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    path: JString<'local>,
    format: JString<'local>,
    password: JString<'local>,
    dest_dir: JString<'local>,
    callback: JObject<'local>,
) -> JByteArray<'local> {
    let res = catch_unwind(AssertUnwindSafe(|| -> EngineResult<Vec<u8>> {
        let p = get_string(&mut env, &path)?;
        let f = ArchiveFormat::parse(&get_string(&mut env, &format)?)?;
        let pw = get_opt_string(&mut env, &password)?;
        let dest = get_string(&mut env, &dest_dir)?;
        let mut progress = JniProgress {
            env: &mut env,
            callback: &callback,
        };
        let errors = match f {
            ArchiveFormat::Zip => {
                zip_engine::extract(Path::new(&p), pw.as_deref(), Path::new(&dest), &mut progress)?
            }
            ArchiveFormat::SevenZip => {
                sevenz_engine::extract(Path::new(&p), pw.as_deref(), Path::new(&dest), &mut progress)?
            }
            ArchiveFormat::Rar => {
                rar_engine::extract(Path::new(&p), pw.as_deref(), Path::new(&dest), &mut progress)?
            }
            other => {
                tar_engine::extract(Path::new(&p), other, Path::new(&dest), &mut progress)?
            }
        };
        Ok(encode_strings(&errors))
    }));
    match res {
        Ok(Ok(bytes)) => env.byte_array_from_slice(&bytes).unwrap_or_default(),
        Ok(Err(err)) => {
            throw_engine_error(&mut env, err);
            JByteArray::default()
        }
        Err(_) => {
            throw_engine_error(
                &mut env,
                EngineError::Other("Native panic in extract".to_string()),
            );
            JByteArray::default()
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_org_openz_core_archive_RustArchiveEngine_extractEntry(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
    format: JString,
    password: JString,
    entry_name: JString,
    dest_path: JString,
) -> jboolean {
    let res = catch_unwind(AssertUnwindSafe(|| -> EngineResult<bool> {
        let p = get_string(&mut env, &path)?;
        let f = ArchiveFormat::parse(&get_string(&mut env, &format)?)?;
        let pw = get_opt_string(&mut env, &password)?;
        let entry = get_string(&mut env, &entry_name)?;
        let dest = get_string(&mut env, &dest_path)?;
        match f {
            ArchiveFormat::Zip => {
                zip_engine::extract_entry(Path::new(&p), pw.as_deref(), &entry, Path::new(&dest))
            }
            ArchiveFormat::SevenZip => {
                sevenz_engine::extract_entry(Path::new(&p), pw.as_deref(), &entry, Path::new(&dest))
            }
            ArchiveFormat::Rar => {
                rar_engine::extract_entry(Path::new(&p), pw.as_deref(), &entry, Path::new(&dest))
            }
            other => tar_engine::extract_entry(Path::new(&p), other, &entry, Path::new(&dest)),
        }
    }));
    match res {
        Ok(Ok(found)) => {
            if found {
                JNI_TRUE
            } else {
                JNI_FALSE
            }
        }
        Ok(Err(err)) => {
            throw_engine_error(&mut env, err);
            JNI_FALSE
        }
        Err(_) => {
            throw_engine_error(
                &mut env,
                EngineError::Other("Native panic in extractEntry".to_string()),
            );
            JNI_FALSE
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_org_openz_core_archive_RustArchiveEngine_extractSelected<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    path: JString<'local>,
    format: JString<'local>,
    password: JString<'local>,
    inner_base: JString<'local>,
    selected_paths: JObjectArray<'local>,
    selected_dirs: JBooleanArray<'local>,
    dest_dir: JString<'local>,
    callback: JObject<'local>,
) -> JByteArray<'local> {
    let res = catch_unwind(AssertUnwindSafe(|| -> EngineResult<Vec<u8>> {
        let p = get_string(&mut env, &path)?;
        let f = ArchiveFormat::parse(&get_string(&mut env, &format)?)?;
        let pw = get_opt_string(&mut env, &password)?;
        let base = get_string(&mut env, &inner_base)?;
        let sel_paths = get_string_array(&mut env, &selected_paths)?;
        let sel_dirs = get_bool_array(&mut env, &selected_dirs)?;
        let selected: Vec<(String, bool)> = sel_paths.into_iter().zip(sel_dirs).collect();
        let dest = get_string(&mut env, &dest_dir)?;
        let mut progress = JniProgress {
            env: &mut env,
            callback: &callback,
        };
        let errors = match f {
            ArchiveFormat::Zip => zip_engine::extract_selected(
                Path::new(&p),
                pw.as_deref(),
                &base,
                &selected,
                Path::new(&dest),
                &mut progress,
            )?,
            ArchiveFormat::SevenZip => sevenz_engine::extract_selected(
                Path::new(&p),
                pw.as_deref(),
                &base,
                &selected,
                Path::new(&dest),
                &mut progress,
            )?,
            ArchiveFormat::Rar => rar_engine::extract_selected(
                Path::new(&p),
                pw.as_deref(),
                &base,
                &selected,
                Path::new(&dest),
                &mut progress,
            )?,
            other => tar_engine::extract_selected(
                Path::new(&p),
                other,
                &base,
                &selected,
                Path::new(&dest),
                &mut progress,
            )?,
        };
        Ok(encode_strings(&errors))
    }));
    match res {
        Ok(Ok(bytes)) => env.byte_array_from_slice(&bytes).unwrap_or_default(),
        Ok(Err(err)) => {
            throw_engine_error(&mut env, err);
            JByteArray::default()
        }
        Err(_) => {
            throw_engine_error(
                &mut env,
                EngineError::Other("Native panic in extractSelected".to_string()),
            );
            JByteArray::default()
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_org_openz_core_archive_RustArchiveEngine_create<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    source_paths: JObjectArray<'local>,
    source_names: JObjectArray<'local>,
    dest_path: JString<'local>,
    format: JString<'local>,
    password: JString<'local>,
    level: jint,
    callback: JObject<'local>,
) {
    let res = catch_unwind(AssertUnwindSafe(|| -> EngineResult<()> {
        let paths = get_string_array(&mut env, &source_paths)?;
        let names = get_string_array(&mut env, &source_names)?;
        let sources: Vec<(PathBuf, String)> = paths
            .into_iter()
            .zip(names)
            .map(|(p, n)| (PathBuf::from(p), n))
            .collect();
        let dest = get_string(&mut env, &dest_path)?;
        let f = ArchiveFormat::parse(&get_string(&mut env, &format)?)?;
        let pw = get_opt_string(&mut env, &password)?;
        let mut progress = JniProgress {
            env: &mut env,
            callback: &callback,
        };
        match f {
            ArchiveFormat::Zip => {
                zip_engine::create(&sources, Path::new(&dest), pw.as_deref(), level, &mut progress)
            }
            ArchiveFormat::SevenZip => {
                sevenz_engine::create(&sources, Path::new(&dest), pw.as_deref(), level, &mut progress)
            }
            ArchiveFormat::Tar
            | ArchiveFormat::TarGz
            | ArchiveFormat::TarBz2
            | ArchiveFormat::TarXz
            | ArchiveFormat::TarZst
            | ArchiveFormat::TarLz4
            | ArchiveFormat::Gzip
            | ArchiveFormat::Bzip2
            | ArchiveFormat::Xz
            | ArchiveFormat::Zstd
            | ArchiveFormat::Lz4 => {
                tar_engine::create(&sources, Path::new(&dest), f, level, &mut progress)
            }
            ArchiveFormat::Rar => Err(EngineError::UnsupportedFormat(
                "RAR creation is not supported by OpenZ yet".to_string(),
            )),
        }
    }));
    match res {
        Ok(Ok(())) => {}
        Ok(Err(err)) => throw_engine_error(&mut env, err),
        Err(_) => {
            throw_engine_error(
                &mut env,
                EngineError::Other("Native panic in create".to_string()),
            );
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_org_openz_core_archive_RustArchiveEngine_updateZipEntry(
    mut env: JNIEnv,
    _class: JClass,
    archive_path: JString,
    entry_path: JString,
    replacement_path: JString,
    password: JString,
) {
    let res = catch_unwind(AssertUnwindSafe(|| -> EngineResult<()> {
        let arch = get_string(&mut env, &archive_path)?;
        let entry = get_string(&mut env, &entry_path)?;
        let repl = get_string(&mut env, &replacement_path)?;
        let pw = get_opt_string(&mut env, &password)?;
        zip_engine::update_entry(Path::new(&arch), &entry, Path::new(&repl), pw.as_deref())
    }));
    match res {
        Ok(Ok(())) => {}
        Ok(Err(err)) => throw_engine_error(&mut env, err),
        Err(_) => {
            throw_engine_error(
                &mut env,
                EngineError::Other("Native panic in updateZipEntry".to_string()),
            );
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_org_openz_core_archive_RustArchiveEngine_deleteZipEntries(
    mut env: JNIEnv,
    _class: JClass,
    archive_path: JString,
    entry_paths: JObjectArray,
) {
    let res = catch_unwind(AssertUnwindSafe(|| -> EngineResult<()> {
        let arch = get_string(&mut env, &archive_path)?;
        let entries = get_string_array(&mut env, &entry_paths)?;
        zip_engine::delete_entries(Path::new(&arch), &entries)
    }));
    match res {
        Ok(Ok(())) => {}
        Ok(Err(err)) => throw_engine_error(&mut env, err),
        Err(_) => {
            throw_engine_error(
                &mut env,
                EngineError::Other("Native panic in deleteZipEntries".to_string()),
            );
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_org_openz_core_archive_RustArchiveEngine_addFileToZip(
    mut env: JNIEnv,
    _class: JClass,
    archive_path: JString,
    source_path: JString,
    entry_path: JString,
    password: JString,
    level: jint,
) {
    let res = catch_unwind(AssertUnwindSafe(|| -> EngineResult<()> {
        let arch = get_string(&mut env, &archive_path)?;
        let src = get_string(&mut env, &source_path)?;
        let entry = get_string(&mut env, &entry_path)?;
        let pw = get_opt_string(&mut env, &password)?;
        zip_engine::add_file(Path::new(&arch), Path::new(&src), &entry, pw.as_deref(), level)
    }));
    match res {
        Ok(Ok(())) => {}
        Ok(Err(err)) => throw_engine_error(&mut env, err),
        Err(_) => {
            throw_engine_error(
                &mut env,
                EngineError::Other("Native panic in addFileToZip".to_string()),
            );
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::model::{safe_resolve, NoopProgress};
    use std::fs;
    use tempfile::tempdir;

    #[test]
    fn safe_resolve_normalizes_and_rejects_traversal() {
        let dir = tempdir().unwrap();
        let nested = safe_resolve(dir.path(), "dir\\sub\\file.txt").unwrap();
        assert_eq!(nested, dir.path().join("dir").join("sub").join("file.txt"));
        assert!(safe_resolve(dir.path(), "../escape.txt").is_err());
    }

    #[test]
    fn zip_roundtrip_and_edit() {
        let dir = tempdir().unwrap();
        let a = dir.path().join("a.txt");
        let b = dir.path().join("b.txt");
        fs::write(&a, "hello").unwrap();
        fs::write(&b, "world").unwrap();
        let zip_path = dir.path().join("test.zip");

        zip_engine::create(
            &[(a.clone(), "a.txt".into())],
            &zip_path,
            None,
            6,
            &mut NoopProgress,
        )
        .unwrap();
        zip_engine::add_file(&zip_path, &b, "b.txt", None, 6).unwrap();
        zip_engine::delete_entries(&zip_path, &["a.txt".into()]).unwrap();

        let nodes = zip_engine::list(&zip_path).unwrap();
        assert_eq!(nodes.len(), 1);
        assert_eq!(nodes[0].full_name, "b.txt");
    }

    #[test]
    fn zip_aes_roundtrip() {
        let dir = tempdir().unwrap();
        let a = dir.path().join("secret.txt");
        fs::write(&a, "top-secret").unwrap();
        let zip_path = dir.path().join("enc.zip");
        zip_engine::create(
            &[(a, "secret.txt".into())],
            &zip_path,
            Some("pass"),
            5,
            &mut NoopProgress,
        )
        .unwrap();
        assert!(zip_engine::is_encrypted(&zip_path));
        let out = dir.path().join("out.txt");
        assert!(matches!(
            zip_engine::extract_entry(&zip_path, None, "secret.txt", &out),
            Err(EngineError::PasswordRequired)
        ));
        assert!(zip_engine::extract_entry(&zip_path, Some("pass"), "secret.txt", &out).unwrap());
        assert_eq!(fs::read_to_string(&out).unwrap(), "top-secret");
    }

    #[test]
    fn sevenz_roundtrip_encrypted() {
        let dir = tempdir().unwrap();
        let a = dir.path().join("secret.txt");
        fs::write(&a, "secret-7z").unwrap();
        let sz_path = dir.path().join("enc.7z");
        sevenz_engine::create(
            &[(a, "secret.txt".into())],
            &sz_path,
            Some("pass"),
            5,
            &mut NoopProgress,
        )
        .unwrap();
        assert!(sevenz_engine::is_encrypted(&sz_path));
        let out = dir.path().join("out.txt");
        assert!(
            sevenz_engine::extract_entry(&sz_path, Some("pass"), "secret.txt", &out).unwrap()
        );
        assert_eq!(fs::read_to_string(&out).unwrap(), "secret-7z");
    }

    #[test]
    fn rar5_magic_detection() {
        let dir = tempdir().unwrap();
        let rar5 = dir.path().join("v5.rar");
        let rar4 = dir.path().join("v4.rar");
        fs::write(&rar5, [0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x01, 0x00, 0x00]).unwrap();
        fs::write(&rar4, [0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x00, 0x00]).unwrap();
        assert!(rar_engine::is_rar5(&rar5));
        assert!(!rar_engine::is_rar5(&rar4));
    }

    #[test]
    fn tar_zst_and_lz4_roundtrip() {
        let dir = tempdir().unwrap();
        let src = dir.path().join("hello.txt");
        fs::write(&src, "hello zstd and lz4").unwrap();

        for (fmt, ext) in [
            (ArchiveFormat::TarZst, "tar.zst"),
            (ArchiveFormat::TarLz4, "tar.lz4"),
        ] {
            let arc = dir.path().join(format!("test.{ext}"));
            tar_engine::create(
                &[(src.clone(), "hello.txt".into())],
                &arc,
                fmt,
                5,
                &mut NoopProgress,
            )
            .unwrap();
            let nodes = tar_engine::list(&arc, fmt, &mut NoopProgress).unwrap();
            assert_eq!(nodes.len(), 1);
            assert_eq!(nodes[0].full_name, "hello.txt");
            let out = dir.path().join(format!("out_{ext}"));
            let errs = tar_engine::extract(&arc, fmt, &out, &mut NoopProgress).unwrap();
            assert!(errs.is_empty());
            assert_eq!(
                fs::read_to_string(out.join("hello.txt")).unwrap(),
                "hello zstd and lz4"
            );
        }
    }

    #[test]
    fn single_stream_zst_and_lz4_roundtrip() {
        let dir = tempdir().unwrap();
        let src = dir.path().join("data.txt");
        fs::write(&src, "stream test 123").unwrap();

        for (fmt, ext) in [
            (ArchiveFormat::Zstd, "zst"),
            (ArchiveFormat::Lz4, "lz4"),
        ] {
            let arc = dir.path().join(format!("data.txt.{ext}"));
            tar_engine::create(
                &[(src.clone(), "data.txt".into())],
                &arc,
                fmt,
                5,
                &mut NoopProgress,
            )
            .unwrap();
            let out = dir.path().join(format!("out_s_{ext}"));
            let errs = tar_engine::extract(&arc, fmt, &out, &mut NoopProgress).unwrap();
            assert!(errs.is_empty());
            assert_eq!(
                fs::read_to_string(out.join("data.txt")).unwrap(),
                "stream test 123"
            );
        }
    }

    struct FixedConflict(ConflictAction);
    impl ProgressReporter for FixedConflict {
        fn on_progress(&mut self, _detail: &str, _current: i32, _total: i32) {}
        fn is_cancelled(&mut self) -> bool {
            false
        }
        fn on_conflict(&mut self, _name: &str, _is_dir: bool) -> ConflictAction {
            self.0
        }
    }

    fn write_solid_7z(path: &Path, files: &[(&str, &[u8])], password: Option<&str>) {
        use sevenz_rust2::encoder_options::{AesEncoderOptions, Lzma2Options};
        use sevenz_rust2::{ArchiveEntry, ArchiveWriter, SourceReader};
        let mut writer = ArchiveWriter::create(path).unwrap();
        let lzma = Lzma2Options::from_level(5);
        if let Some(pw) = password {
            writer.set_content_methods(vec![
                AesEncoderOptions::new(pw.into()).into(),
                lzma.into(),
            ]);
        } else {
            writer.set_content_methods(vec![lzma.into()]);
        }
        let entries: Vec<ArchiveEntry> = files
            .iter()
            .map(|(name, _)| ArchiveEntry::new_file(name))
            .collect();
        let readers: Vec<SourceReader<std::io::Cursor<Vec<u8>>>> = files
            .iter()
            .map(|(_, data)| SourceReader::new(std::io::Cursor::new(data.to_vec())))
            .collect();
        writer.push_archive_entries(entries, readers).unwrap();
        writer.finish().unwrap();
    }

    #[test]
    fn solid_sevenz_extract_entry_and_selected() {
        let dir = tempdir().unwrap();
        let sz_path = dir.path().join("solid.7z");
        let files: &[(&str, &[u8])] = &[
            ("first.txt", b"alpha-solid-11111"),
            ("sub/second.txt", b"beta-solid-2222222"),
            ("third.txt", b"gamma-solid-333333333"),
        ];
        write_solid_7z(&sz_path, files, None);

        let out2 = dir.path().join("out2.txt");
        assert!(sevenz_engine::extract_entry(&sz_path, None, "sub/second.txt", &out2).unwrap());
        assert_eq!(fs::read(&out2).unwrap(), b"beta-solid-2222222");

        let out3 = dir.path().join("out3.txt");
        assert!(sevenz_engine::extract_entry(&sz_path, None, "third.txt", &out3).unwrap());
        assert_eq!(fs::read(&out3).unwrap(), b"gamma-solid-333333333");

        let sel_dir = dir.path().join("sel");
        let errs = sevenz_engine::extract_selected(
            &sz_path,
            None,
            "",
            &[("third.txt".into(), false), ("sub".into(), true)],
            &sel_dir,
            &mut NoopProgress,
        )
        .unwrap();
        assert!(errs.is_empty());
        assert_eq!(
            fs::read(sel_dir.join("third.txt")).unwrap(),
            b"gamma-solid-333333333"
        );
        assert_eq!(
            fs::read(sel_dir.join("sub").join("second.txt")).unwrap(),
            b"beta-solid-2222222"
        );
        assert!(!sel_dir.join("first.txt").exists());
    }

    #[test]
    fn solid_sevenz_encrypted_password_errors() {
        let dir = tempdir().unwrap();
        let sz_path = dir.path().join("solid_enc.7z");
        let files: &[(&str, &[u8])] = &[
            ("a.txt", b"secret-a-00000000"),
            ("b.txt", b"secret-b-11111111"),
        ];
        write_solid_7z(&sz_path, files, Some("pass"));
        assert!(sevenz_engine::is_encrypted(&sz_path));

        let out_dir = dir.path().join("out");
        assert!(matches!(
            sevenz_engine::extract(&sz_path, None, &out_dir, &mut NoopProgress),
            Err(EngineError::PasswordRequired)
        ));
        assert!(matches!(
            sevenz_engine::extract(&sz_path, Some("wrong"), &out_dir, &mut NoopProgress),
            Err(EngineError::WrongPassword)
        ));
        assert!(sevenz_engine::extract(&sz_path, Some("pass"), &out_dir, &mut NoopProgress)
            .unwrap()
            .is_empty());
        assert_eq!(fs::read(out_dir.join("b.txt")).unwrap(), b"secret-b-11111111");

        let single = dir.path().join("single.txt");
        assert!(matches!(
            sevenz_engine::extract_entry(&sz_path, None, "b.txt", &single),
            Err(EngineError::PasswordRequired)
        ));
        assert!(matches!(
            sevenz_engine::extract_entry(&sz_path, Some("wrong"), "b.txt", &single),
            Err(EngineError::WrongPassword)
        ));
        assert!(sevenz_engine::extract_entry(&sz_path, Some("pass"), "b.txt", &single).unwrap());
        assert_eq!(fs::read(&single).unwrap(), b"secret-b-11111111");

        let sel_dir = dir.path().join("sel");
        assert!(matches!(
            sevenz_engine::extract_selected(
                &sz_path,
                None,
                "",
                &[("b.txt".into(), false)],
                &sel_dir,
                &mut NoopProgress
            ),
            Err(EngineError::PasswordRequired)
        ));
        assert!(matches!(
            sevenz_engine::extract_selected(
                &sz_path,
                Some("wrong"),
                "",
                &[("b.txt".into(), false)],
                &sel_dir,
                &mut NoopProgress
            ),
            Err(EngineError::WrongPassword)
        ));
        assert!(sevenz_engine::extract_selected(
            &sz_path,
            Some("pass"),
            "",
            &[("b.txt".into(), false)],
            &sel_dir,
            &mut NoopProgress
        )
        .unwrap()
        .is_empty());
        assert_eq!(fs::read(sel_dir.join("b.txt")).unwrap(), b"secret-b-11111111");
    }

    #[test]
    fn zip_delete_directory_removes_children() {
        let dir = tempdir().unwrap();
        let tree = dir.path().join("dir");
        fs::create_dir_all(tree.join("sub")).unwrap();
        fs::write(tree.join("a.txt"), "a").unwrap();
        fs::write(tree.join("sub").join("b.txt"), "b").unwrap();
        let keep = dir.path().join("keep.txt");
        fs::write(&keep, "keep").unwrap();
        let zip_path = dir.path().join("tree.zip");

        zip_engine::create(
            &[(tree, "dir".into()), (keep, "keep.txt".into())],
            &zip_path,
            None,
            5,
            &mut NoopProgress,
        )
        .unwrap();

        zip_engine::delete_entries(&zip_path, &["dir/".into()]).unwrap();
        let nodes = zip_engine::list(&zip_path).unwrap();
        assert_eq!(nodes.len(), 1);
        assert_eq!(nodes[0].full_name, "keep.txt");
    }

    #[test]
    fn zip_conflict_actions_overwrite_skip_keep_both_cancel() {
        let dir = tempdir().unwrap();
        let a = dir.path().join("a.txt");
        let b = dir.path().join("b.txt");
        fs::write(&a, "zip-a").unwrap();
        fs::write(&b, "zip-b").unwrap();
        let zip_path = dir.path().join("conflict.zip");
        zip_engine::create(
            &[(a, "a.txt".into()), (b, "b.txt".into())],
            &zip_path,
            None,
            5,
            &mut NoopProgress,
        )
        .unwrap();

        let out = dir.path().join("out");
        fs::create_dir_all(&out).unwrap();
        fs::write(out.join("a.txt"), "old-a").unwrap();

        // Skip keeps existing a.txt while extracting b.txt.
        zip_engine::extract(
            &zip_path,
            None,
            &out,
            &mut FixedConflict(ConflictAction::Skip),
        )
        .unwrap();
        assert_eq!(fs::read_to_string(out.join("a.txt")).unwrap(), "old-a");
        assert_eq!(fs::read_to_string(out.join("b.txt")).unwrap(), "zip-b");

        // KeepBoth writes "a (1).txt".
        fs::remove_file(out.join("b.txt")).unwrap();
        zip_engine::extract(
            &zip_path,
            None,
            &out,
            &mut FixedConflict(ConflictAction::KeepBoth),
        )
        .unwrap();
        assert_eq!(fs::read_to_string(out.join("a.txt")).unwrap(), "old-a");
        assert_eq!(fs::read_to_string(out.join("a (1).txt")).unwrap(), "zip-a");

        // Cancel stops before extracting b.txt.
        fs::remove_file(out.join("b.txt")).unwrap();
        zip_engine::extract(
            &zip_path,
            None,
            &out,
            &mut FixedConflict(ConflictAction::Cancel),
        )
        .unwrap();
        assert_eq!(fs::read_to_string(out.join("a.txt")).unwrap(), "old-a");
        assert!(!out.join("b.txt").exists());

        // Overwrite replaces existing a.txt.
        zip_engine::extract(
            &zip_path,
            None,
            &out,
            &mut FixedConflict(ConflictAction::Overwrite),
        )
        .unwrap();
        assert_eq!(fs::read_to_string(out.join("a.txt")).unwrap(), "zip-a");
    }

    #[test]
    fn zip_wrong_password_and_io_error_preserved() {
        let dir = tempdir().unwrap();
        let src = dir.path().join("secret.txt");
        fs::write(&src, "classified").unwrap();
        let zip_path = dir.path().join("enc.zip");
        zip_engine::create(
            &[(src, "secret.txt".into())],
            &zip_path,
            Some("pass"),
            5,
            &mut NoopProgress,
        )
        .unwrap();

        let out = dir.path().join("out");
        assert!(matches!(
            zip_engine::extract(&zip_path, None, &out, &mut NoopProgress),
            Err(EngineError::PasswordRequired)
        ));
        assert!(matches!(
            zip_engine::extract(&zip_path, Some("wrong"), &out, &mut NoopProgress),
            Err(EngineError::WrongPassword)
        ));
        assert!(zip_engine::extract(&zip_path, Some("pass"), &out, &mut NoopProgress)
            .unwrap()
            .is_empty());
        assert_eq!(
            fs::read_to_string(out.join("secret.txt")).unwrap(),
            "classified"
        );

        let missing = dir.path().join("does-not-exist.zip");
        match zip_engine::extract(&missing, None, &out, &mut NoopProgress) {
            Err(EngineError::Io(e)) => assert!(!e.to_string().is_empty()),
            other => panic!("expected EngineError::Io, got {other:?}"),
        }
    }

    #[test]
    fn tar_dot_slash_normalization_and_single_stream_selected() {
        let dir = tempdir().unwrap();
        let tar_path = dir.path().join("dots.tar");
        {
            let file = fs::File::create(&tar_path).unwrap();
            let mut builder = tar::Builder::new(file);
            let data = b"hello tar";
            let mut header = tar::Header::new_gnu();
            header.set_size(data.len() as u64);
            header.set_mode(0o644);
            header.set_cksum();
            builder.append_data(&mut header, "./a.txt", &data[..]).unwrap();
            builder.finish().unwrap();
        }
        let nodes = tar_engine::list(&tar_path, ArchiveFormat::Tar, &mut NoopProgress).unwrap();
        assert_eq!(nodes.len(), 1);
        assert_eq!(nodes[0].full_name, "a.txt");

        let out_tar = dir.path().join("out_tar");
        let errs = tar_engine::extract(&tar_path, ArchiveFormat::Tar, &out_tar, &mut NoopProgress)
            .unwrap();
        assert!(errs.is_empty());
        assert_eq!(fs::read_to_string(out_tar.join("a.txt")).unwrap(), "hello tar");

        let src = dir.path().join("note.txt");
        fs::write(&src, "gz single stream").unwrap();
        let gz_path = dir.path().join("note.txt.gz");
        tar_engine::create(
            &[(src, "note.txt".into())],
            &gz_path,
            ArchiveFormat::Gzip,
            5,
            &mut NoopProgress,
        )
        .unwrap();
        let out_gz = dir.path().join("out_gz");
        let sel_errs = tar_engine::extract_selected(
            &gz_path,
            ArchiveFormat::Gzip,
            "",
            &[("note.txt".into(), false)],
            &out_gz,
            &mut NoopProgress,
        )
        .unwrap();
        assert!(sel_errs.is_empty());
        assert_eq!(
            fs::read_to_string(out_gz.join("note.txt")).unwrap(),
            "gz single stream"
        );
    }

    #[test]
    fn is_encrypted_false_for_corrupt_archives() {
        let dir = tempdir().unwrap();
        let garbage = dir.path().join("corrupt.bin");
        fs::write(&garbage, b"this is definitely not a valid archive at all").unwrap();
        assert!(!zip_engine::is_encrypted(&garbage));
        assert!(!sevenz_engine::is_encrypted(&garbage));
        assert!(!rar_engine::is_encrypted(&garbage));
    }
}
