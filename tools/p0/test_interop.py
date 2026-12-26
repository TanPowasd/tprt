"""Mutation checks do not touch the source tree or load a deliberately invalid library."""
import unittest

from contracts import parse
from interop import SPEC, CASES, check_callback_types, compare, sources


class NativeDeclarations(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.spec = parse(SPEC.read_bytes())
        cls.files = sources()

    def changed(self, file, old, replacement, diagnostic):
        self.assertIn(old, self.files[file])
        files = dict(self.files)
        files[file] = files[file].replace(old, replacement, 1)
        errors = compare(self.spec, files)
        self.assertTrue(any(diagnostic in line for line in errors), errors)

    def test_exact_inventory(self):
        self.assertEqual([21, 9], [len(x['methods']) for x in self.spec['jni'].values()])
        self.assertEqual(5, len(self.spec['c']))
        self.assertEqual([], compare(self.spec, self.files))
        cases = parse((CASES / 'operators-v1.json').read_bytes())
        self.assertEqual(len(cases), len({x['name'] for x in cases}))
        self.assertEqual(set(self.spec['operators']), {x['op'] for x in cases})
        self.assertEqual(['nonpositive-cap-retains-existing-extreme-difference'],
                         [x['name'] for x in cases if 'nativeExpected' in x])

    def test_java_order_even_for_identical_descriptors(self):
        self.changed('NativePoolBridge', 'long uuidHi, long uuidLo', 'long uuidLo, long uuidHi',
                     'nativeGetPools/params')

    def test_rust_argument_and_jni_receiver(self):
        self.changed('lib.rs', 'uuid_hi: jlong', 'uuid_hi: jint', 'nativeSetPolicy/params')
        self.changed('ops.rs', '_cls: jclass', '_cls: jobject', 'nativeGetOpsAbiVersion/params')

    def test_calling_convention_and_export(self):
        self.changed('lib.rs', 'extern "system"', 'extern "C"', 'nativeGetAbiVersion')
        self.changed('ops.rs', '#[no_mangle]', '', 'nativeGetOpsAbiVersion')

    def test_array_width_return_type_and_slot(self):
        self.changed('NativeOpsBridge', 'int[] outIndices', 'long[] outIndices', 'nativeConeFilterIndices/descriptor')
        self.changed('NativeOpsBridge', 'int nativeAimConeBest(', 'long nativeAimConeBest(', 'nativeAimConeBest/descriptor')
        self.changed('jni_sys.rs', 'pub type jboolean = u8;', 'pub type jboolean = u32;', 'jniTypes/jboolean')
        self.changed('jni_sys.rs', 'pub reserved0: *const c_void,', '', 'jniSlots/get_direct_buffer_address')

    def test_c_order_and_pointer_direction(self):
        self.changed('ops.rs', 'px: *const f64,', 'px: *mut f64,', 'extern-C/tprt_c_cone_filter_indices')
        self.changed('tprt_ops.c', 'int32_t tprt_c_ops_capability_flags(void)',
                     'void tprt_c_ops_capability_flags(void)', 'C/tprt_c_ops_capability_flags/return')
        self.changed('ops.rs', 'tip_x: f64,\n            tip_y: f64,',
                     'tip_y: f64,\n            tip_x: f64,', 'extern-C/tprt_c_cone_filter_indices/params')

    def test_jdk_callback_type_drift(self):
        header = 'void (JNICALL *SetFloatArrayRegion)(JNIEnv *env, jfloatArray a, jsize pos, jsize n, const jfloat *buf);'
        rust = ('pub set_float_array_region: unsafe extern "system" fn('
                'env: *mut JNIEnv, array: jfloatArray, start: jsize, len: jsize, buf: *const jfloat),')
        check_callback_types(rust, header)
        with self.assertRaisesRegex(ValueError, 'set_float_array_region'):
            check_callback_types(rust.replace('*const jfloat', '*mut jfloat'), header)

    def test_abi_constants_and_outcome_order(self):
        self.changed('ops.rs', 'OPS_ABI_VERSION: i32 = 1', 'OPS_ABI_VERSION: i32 = 2', 'version/ops.rs')
        self.changed('ledger.rs', 'FLAG_NEUTRALIZED: i32 = 1 << 4', 'FLAG_NEUTRALIZED: i32 = 1 << 5',
                     'rust/constants/FLAG_NEUTRALIZED')
        self.changed('PoolBackend', 'float damagePool, float healPool', 'float healPool, float damagePool',
                     'poolOutputs/PoolLevels')


if __name__ == '__main__':
    unittest.main()
