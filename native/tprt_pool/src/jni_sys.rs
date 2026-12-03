#![allow(non_camel_case_types, non_snake_case, dead_code)]

use std::ffi::{c_char, c_void, CStr};
use std::ptr;

pub type jint = i32;
pub type jlong = i64;
pub type jbyte = i8;
pub type jboolean = u8;
pub type jchar = u16;
pub type jshort = i16;
pub type jfloat = f32;
pub type jdouble = f64;
pub type jsize = jint;

pub type jobject = *mut c_void;
pub type jclass = jobject;
pub type jstring = jobject;
pub type jarray = jobject;
pub type jintArray = jarray;
pub type jlongArray = jarray;
pub type jfloatArray = jarray;
pub type jdoubleArray = jarray;
pub type jbooleanArray = jarray;

pub const JNI_FALSE: jboolean = 0;
pub const JNI_TRUE: jboolean = 1;

/// Exact layout of `struct JNINativeInterface_` from JDK 17 `jni.h`.
#[repr(C)]
pub struct JNINativeInterface {
    pub reserved0: *const c_void,
    pub reserved1: *const c_void,
    pub reserved2: *const c_void,
    pub reserved3: *const c_void,
    pub get_version: *const c_void,
    pub define_class: *const c_void,
    pub find_class: *const c_void,
    pub from_reflected_method: *const c_void,
    pub from_reflected_field: *const c_void,
    pub to_reflected_method: *const c_void,
    pub get_superclass: *const c_void,
    pub is_assignable_from: *const c_void,
    pub to_reflected_field: *const c_void,
    pub throw: *const c_void,
    pub throw_new: *const c_void,
    pub exception_occurred: *const c_void,
    pub exception_describe: *const c_void,
    pub exception_clear: *const c_void,
    pub fatal_error: *const c_void,
    pub push_local_frame: *const c_void,
    pub pop_local_frame: *const c_void,
    pub new_global_ref: *const c_void,
    pub delete_global_ref: *const c_void,
    pub delete_local_ref: *const c_void,
    pub is_same_object: *const c_void,
    pub new_local_ref: *const c_void,
    pub ensure_local_capacity: *const c_void,
    pub alloc_object: *const c_void,
    pub new_object: *const c_void,
    pub new_object_v: *const c_void,
    pub new_object_a: *const c_void,
    pub get_object_class: *const c_void,
    pub is_instance_of: *const c_void,
    pub get_method_id: *const c_void,
    pub call_object_method: *const c_void,
    pub call_object_method_v: *const c_void,
    pub call_object_method_a: *const c_void,
    pub call_boolean_method: *const c_void,
    pub call_boolean_method_v: *const c_void,
    pub call_boolean_method_a: *const c_void,
    pub call_byte_method: *const c_void,
    pub call_byte_method_v: *const c_void,
    pub call_byte_method_a: *const c_void,
    pub call_char_method: *const c_void,
    pub call_char_method_v: *const c_void,
    pub call_char_method_a: *const c_void,
    pub call_short_method: *const c_void,
    pub call_short_method_v: *const c_void,
    pub call_short_method_a: *const c_void,
    pub call_int_method: *const c_void,
    pub call_int_method_v: *const c_void,
    pub call_int_method_a: *const c_void,
    pub call_long_method: *const c_void,
    pub call_long_method_v: *const c_void,
    pub call_long_method_a: *const c_void,
    pub call_float_method: *const c_void,
    pub call_float_method_v: *const c_void,
    pub call_float_method_a: *const c_void,
    pub call_double_method: *const c_void,
    pub call_double_method_v: *const c_void,
    pub call_double_method_a: *const c_void,
    pub call_void_method: *const c_void,
    pub call_void_method_v: *const c_void,
    pub call_void_method_a: *const c_void,
    pub call_nonvirtual_object_method: *const c_void,
    pub call_nonvirtual_object_method_v: *const c_void,
    pub call_nonvirtual_object_method_a: *const c_void,
    pub call_nonvirtual_boolean_method: *const c_void,
    pub call_nonvirtual_boolean_method_v: *const c_void,
    pub call_nonvirtual_boolean_method_a: *const c_void,
    pub call_nonvirtual_byte_method: *const c_void,
    pub call_nonvirtual_byte_method_v: *const c_void,
    pub call_nonvirtual_byte_method_a: *const c_void,
    pub call_nonvirtual_char_method: *const c_void,
    pub call_nonvirtual_char_method_v: *const c_void,
    pub call_nonvirtual_char_method_a: *const c_void,
    pub call_nonvirtual_short_method: *const c_void,
    pub call_nonvirtual_short_method_v: *const c_void,
    pub call_nonvirtual_short_method_a: *const c_void,
    pub call_nonvirtual_int_method: *const c_void,
    pub call_nonvirtual_int_method_v: *const c_void,
    pub call_nonvirtual_int_method_a: *const c_void,
    pub call_nonvirtual_long_method: *const c_void,
    pub call_nonvirtual_long_method_v: *const c_void,
    pub call_nonvirtual_long_method_a: *const c_void,
    pub call_nonvirtual_float_method: *const c_void,
    pub call_nonvirtual_float_method_v: *const c_void,
    pub call_nonvirtual_float_method_a: *const c_void,
    pub call_nonvirtual_double_method: *const c_void,
    pub call_nonvirtual_double_method_v: *const c_void,
    pub call_nonvirtual_double_method_a: *const c_void,
    pub call_nonvirtual_void_method: *const c_void,
    pub call_nonvirtual_void_method_v: *const c_void,
    pub call_nonvirtual_void_method_a: *const c_void,
    pub get_field_id: *const c_void,
    pub get_object_field: *const c_void,
    pub get_boolean_field: *const c_void,
    pub get_byte_field: *const c_void,
    pub get_char_field: *const c_void,
    pub get_short_field: *const c_void,
    pub get_int_field: *const c_void,
    pub get_long_field: *const c_void,
    pub get_float_field: *const c_void,
    pub get_double_field: *const c_void,
    pub set_object_field: *const c_void,
    pub set_boolean_field: *const c_void,
    pub set_byte_field: *const c_void,
    pub set_char_field: *const c_void,
    pub set_short_field: *const c_void,
    pub set_int_field: *const c_void,
    pub set_long_field: *const c_void,
    pub set_float_field: *const c_void,
    pub set_double_field: *const c_void,
    pub get_static_method_id: *const c_void,
    pub call_static_object_method: *const c_void,
    pub call_static_object_method_v: *const c_void,
    pub call_static_object_method_a: *const c_void,
    pub call_static_boolean_method: *const c_void,
    pub call_static_boolean_method_v: *const c_void,
    pub call_static_boolean_method_a: *const c_void,
    pub call_static_byte_method: *const c_void,
    pub call_static_byte_method_v: *const c_void,
    pub call_static_byte_method_a: *const c_void,
    pub call_static_char_method: *const c_void,
    pub call_static_char_method_v: *const c_void,
    pub call_static_char_method_a: *const c_void,
    pub call_static_short_method: *const c_void,
    pub call_static_short_method_v: *const c_void,
    pub call_static_short_method_a: *const c_void,
    pub call_static_int_method: *const c_void,
    pub call_static_int_method_v: *const c_void,
    pub call_static_int_method_a: *const c_void,
    pub call_static_long_method: *const c_void,
    pub call_static_long_method_v: *const c_void,
    pub call_static_long_method_a: *const c_void,
    pub call_static_float_method: *const c_void,
    pub call_static_float_method_v: *const c_void,
    pub call_static_float_method_a: *const c_void,
    pub call_static_double_method: *const c_void,
    pub call_static_double_method_v: *const c_void,
    pub call_static_double_method_a: *const c_void,
    pub call_static_void_method: *const c_void,
    pub call_static_void_method_v: *const c_void,
    pub call_static_void_method_a: *const c_void,
    pub get_static_field_id: *const c_void,
    pub get_static_object_field: *const c_void,
    pub get_static_boolean_field: *const c_void,
    pub get_static_byte_field: *const c_void,
    pub get_static_char_field: *const c_void,
    pub get_static_short_field: *const c_void,
    pub get_static_int_field: *const c_void,
    pub get_static_long_field: *const c_void,
    pub get_static_float_field: *const c_void,
    pub get_static_double_field: *const c_void,
    pub set_static_object_field: *const c_void,
    pub set_static_boolean_field: *const c_void,
    pub set_static_byte_field: *const c_void,
    pub set_static_char_field: *const c_void,
    pub set_static_short_field: *const c_void,
    pub set_static_int_field: *const c_void,
    pub set_static_long_field: *const c_void,
    pub set_static_float_field: *const c_void,
    pub set_static_double_field: *const c_void,
    pub new_string: *const c_void,
    pub get_string_length: *const c_void,
    pub get_string_chars: *const c_void,
    pub release_string_chars: *const c_void,
    pub new_string_utf: *const c_void,
    pub get_string_utf_length: *const c_void,
    pub get_string_utf_chars: unsafe extern "system" fn(
        env: *mut JNIEnv,
        str: jstring,
        is_copy: *mut jboolean,
    ) -> *const c_char,
    pub release_string_utf_chars:
        unsafe extern "system" fn(env: *mut JNIEnv, str: jstring, chars: *const c_char),
    pub get_array_length: unsafe extern "system" fn(env: *mut JNIEnv, array: jarray) -> jsize,
    pub new_object_array: *const c_void,
    pub get_object_array_element: *const c_void,
    pub set_object_array_element: *const c_void,
    pub new_boolean_array: *const c_void,
    pub new_byte_array: *const c_void,
    pub new_char_array: *const c_void,
    pub new_short_array: *const c_void,
    pub new_int_array: *const c_void,
    pub new_long_array: *const c_void,
    pub new_float_array: *const c_void,
    pub new_double_array: *const c_void,
    pub get_boolean_array_elements: *const c_void,
    pub get_byte_array_elements: *const c_void,
    pub get_char_array_elements: *const c_void,
    pub get_short_array_elements: *const c_void,
    pub get_int_array_elements: *const c_void,
    pub get_long_array_elements: *const c_void,
    pub get_float_array_elements: *const c_void,
    pub get_double_array_elements: *const c_void,
    pub release_boolean_array_elements: *const c_void,
    pub release_byte_array_elements: *const c_void,
    pub release_char_array_elements: *const c_void,
    pub release_short_array_elements: *const c_void,
    pub release_int_array_elements: *const c_void,
    pub release_long_array_elements: *const c_void,
    pub release_float_array_elements: *const c_void,
    pub release_double_array_elements: *const c_void,
    pub get_boolean_array_region: unsafe extern "system" fn(
        env: *mut JNIEnv,
        array: jbooleanArray,
        start: jsize,
        len: jsize,
        buf: *mut jboolean,
    ),
    pub get_byte_array_region: *const c_void,
    pub get_char_array_region: *const c_void,
    pub get_short_array_region: *const c_void,
    pub get_int_array_region: unsafe extern "system" fn(
        env: *mut JNIEnv,
        array: jintArray,
        start: jsize,
        len: jsize,
        buf: *mut jint,
    ),
    pub get_long_array_region: unsafe extern "system" fn(
        env: *mut JNIEnv,
        array: jlongArray,
        start: jsize,
        len: jsize,
        buf: *mut jlong,
    ),
    pub get_float_array_region: unsafe extern "system" fn(
        env: *mut JNIEnv,
        array: jfloatArray,
        start: jsize,
        len: jsize,
        buf: *mut jfloat,
    ),
    pub get_double_array_region: unsafe extern "system" fn(
        env: *mut JNIEnv,
        array: jdoubleArray,
        start: jsize,
        len: jsize,
        buf: *mut jdouble,
    ),
    pub set_boolean_array_region: *const c_void,
    pub set_byte_array_region: *const c_void,
    pub set_char_array_region: *const c_void,
    pub set_short_array_region: *const c_void,
    pub set_int_array_region: unsafe extern "system" fn(
        env: *mut JNIEnv,
        array: jintArray,
        start: jsize,
        len: jsize,
        buf: *const jint,
    ),
    pub set_long_array_region: unsafe extern "system" fn(
        env: *mut JNIEnv,
        array: jlongArray,
        start: jsize,
        len: jsize,
        buf: *const jlong,
    ),
    pub set_float_array_region: unsafe extern "system" fn(
        env: *mut JNIEnv,
        array: jfloatArray,
        start: jsize,
        len: jsize,
        buf: *const jfloat,
    ),
    pub set_double_array_region: unsafe extern "system" fn(
        env: *mut JNIEnv,
        array: jdoubleArray,
        start: jsize,
        len: jsize,
        buf: *const jdouble,
    ),
    pub register_natives: *const c_void,
    pub unregister_natives: *const c_void,
    pub monitor_enter: *const c_void,
    pub monitor_exit: *const c_void,
    pub get_java_vm: *const c_void,
    pub get_string_region: *const c_void,
    pub get_string_utf_region: *const c_void,
    pub get_primitive_array_critical: *const c_void,
    pub release_primitive_array_critical: *const c_void,
    pub get_string_critical: *const c_void,
    pub release_string_critical: *const c_void,
    pub new_weak_global_ref: *const c_void,
    pub delete_weak_global_ref: *const c_void,
    pub exception_check: *const c_void,
    pub new_direct_byte_buffer: *const c_void,
    pub get_direct_buffer_address: unsafe extern "system" fn(env: *mut JNIEnv, buf: jobject) -> *mut c_void,
    pub get_direct_buffer_capacity: unsafe extern "system" fn(env: *mut JNIEnv, buf: jobject) -> jlong,
    pub get_object_ref_type: *const c_void,
    pub get_module: *const c_void,
}

#[repr(C)]
pub struct JNIEnv {
    pub functions: *const JNINativeInterface,
}

/// Convert a nullable `jstring` into a Rust `String`.
///
/// # Safety
/// `env` must be a valid JNI environment pointer and `jstr` must be either null or a valid JNI `jstring`.
pub unsafe fn jstring_to_string(env: *mut JNIEnv, jstr: jstring) -> String {
    if env.is_null() || jstr.is_null() {
        return String::new();
    }
    let funcs = &*(*env).functions;
    let ptr = (funcs.get_string_utf_chars)(env, jstr, ptr::null_mut());
    if ptr.is_null() {
        return String::new();
    }
    let out = CStr::from_ptr(ptr).to_string_lossy().into_owned();
    (funcs.release_string_utf_chars)(env, jstr, ptr);
    out
}

pub unsafe fn get_array_len(env: *mut JNIEnv, arr: jarray) -> usize {
    if env.is_null() || arr.is_null() {
        return 0;
    }
    let funcs = &*(*env).functions;
    (funcs.get_array_length)(env, arr).max(0) as usize
}

pub unsafe fn read_long_array(env: *mut JNIEnv, arr: jlongArray, len: usize) -> Vec<i64> {
    if env.is_null() || arr.is_null() || len == 0 {
        return Vec::new();
    }
    let funcs = &*(*env).functions;
    let actual = get_array_len(env, arr).min(len);
    let mut buf = vec![0i64; actual];
    if actual > 0 {
        (funcs.get_long_array_region)(env, arr, 0, actual as jsize, buf.as_mut_ptr());
    }
    buf
}

pub unsafe fn read_float_array(env: *mut JNIEnv, arr: jfloatArray, len: usize) -> Vec<f32> {
    if env.is_null() || arr.is_null() || len == 0 {
        return Vec::new();
    }
    let funcs = &*(*env).functions;
    let actual = get_array_len(env, arr).min(len);
    let mut buf = vec![0.0f32; actual];
    if actual > 0 {
        (funcs.get_float_array_region)(env, arr, 0, actual as jsize, buf.as_mut_ptr());
    }
    buf
}

pub unsafe fn read_boolean_array(env: *mut JNIEnv, arr: jbooleanArray, len: usize) -> Vec<bool> {
    if env.is_null() || arr.is_null() || len == 0 {
        return Vec::new();
    }
    let funcs = &*(*env).functions;
    let actual = get_array_len(env, arr).min(len);
    let mut raw = vec![0u8; actual];
    if actual > 0 {
        (funcs.get_boolean_array_region)(env, arr, 0, actual as jsize, raw.as_mut_ptr());
    }
    raw.into_iter().map(|b| b != 0).collect()
}

pub unsafe fn read_double_array_into(env: *mut JNIEnv, arr: jdoubleArray, len: usize, out: &mut Vec<f64>) -> usize {
    out.clear();
    if env.is_null() || arr.is_null() || len == 0 {
        return 0;
    }
    let funcs = &*(*env).functions;
    let actual = get_array_len(env, arr).min(len);
    if actual > 0 {
        out.resize(actual, 0.0f64);
        (funcs.get_double_array_region)(env, arr, 0, actual as jsize, out.as_mut_ptr());
    }
    actual
}

pub unsafe fn read_float_array_into(env: *mut JNIEnv, arr: jfloatArray, len: usize, out: &mut Vec<f32>) -> usize {
    out.clear();
    if env.is_null() || arr.is_null() || len == 0 {
        return 0;
    }
    let funcs = &*(*env).functions;
    let actual = get_array_len(env, arr).min(len);
    if actual > 0 {
        out.resize(actual, 0.0f32);
        (funcs.get_float_array_region)(env, arr, 0, actual as jsize, out.as_mut_ptr());
    }
    actual
}

pub unsafe fn write_int_array(env: *mut JNIEnv, arr: jintArray, data: &[i32]) {
    if env.is_null() || arr.is_null() || data.is_empty() {
        return;
    }
    let funcs = &*(*env).functions;
    let cap = get_array_len(env, arr);
    let count = cap.min(data.len());
    if count > 0 {
        (funcs.set_int_array_region)(env, arr, 0, count as jsize, data.as_ptr());
    }
}

pub unsafe fn write_float_array(env: *mut JNIEnv, arr: jfloatArray, data: &[f32]) {
    if env.is_null() || arr.is_null() || data.is_empty() {
        return;
    }
    let funcs = &*(*env).functions;
    let cap = get_array_len(env, arr);
    let count = cap.min(data.len());
    if count > 0 {
        (funcs.set_float_array_region)(env, arr, 0, count as jsize, data.as_ptr());
    }
}

pub unsafe fn write_long_array(env: *mut JNIEnv, arr: jlongArray, data: &[i64]) {
    if env.is_null() || arr.is_null() || data.is_empty() {
        return;
    }
    let funcs = &*(*env).functions;
    let cap = get_array_len(env, arr);
    let count = cap.min(data.len());
    if count > 0 {
        (funcs.set_long_array_region)(env, arr, 0, count as jsize, data.as_ptr());
    }
}

pub unsafe fn direct_buffer_ptr_and_len(env: *mut JNIEnv, buf: jobject) -> Option<(*mut u8, usize)> {
    if env.is_null() || buf.is_null() {
        return None;
    }
    let funcs = &*(*env).functions;
    let addr = (funcs.get_direct_buffer_address)(env, buf);
    if addr.is_null() {
        return None;
    }
    let cap = (funcs.get_direct_buffer_capacity)(env, buf);
    if cap <= 0 {
        return None;
    }
    Some((addr as *mut u8, cap as usize))
}
