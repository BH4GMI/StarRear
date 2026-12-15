
fn load(data: &[u8]) -> Option<mocari::ModelRuntime> {
    use mocari::{json::Model3, moc3::*, ModelRuntime};
    let model = Model3::from_json_str(
        r#"{"Version":3,"FileReferences":{"Moc":"model.moc3","Textures":[]}}"#,
    )
    .ok()?;
    ModelRuntime::new(
        model,
        Moc3CanvasInfo::parse(data).ok()?,
        Moc3ArtMeshes::parse(data).ok()?,
        Moc3ArtMeshKeyforms::parse(data).ok()?,
        Moc3Deformers::parse(data).ok()?,
        Moc3KeyformBindings::parse(data).ok()?,
        Moc3Ids::parse(data).ok()?,
        Moc3OffscreenInfo::parse(data).ok()?,
        Moc3Glues::parse(data).ok()?,
        Moc3Parts::parse(data).ok()?,
        Moc3DrawOrderGroups::parse(data).ok()?,
        None,
    )
}
use jni_sys::{jboolean, jclass, jlong, jobject, JNIEnv};
use mocari::ModelRuntime;
use std::panic::{catch_unwind, AssertUnwindSafe};

// The Java owner serializes all calls, including disposal. Direct buffers
// are borrowed for this call only. A failed update retires the instance.
#[no_mangle]
unsafe extern "system" fn Java_com_live2d_sdk_cubism_framework_model_RearMesh_create(
    env: *mut JNIEnv,
    _: jclass,
    buf: jobject,
) -> jlong {
    let j = &**env;
    let n = j.GetDirectBufferCapacity.unwrap()(env, buf);
    let p = j.GetDirectBufferAddress.unwrap()(env, buf).cast::<u8>();
    if n <= 0 || p.is_null() {
        return 0;
    }
    catch_unwind(|| {
        let mut m = load(std::slice::from_raw_parts(p, n as usize))?;
        m.update_meshes()?;
        Some(Box::into_raw(Box::new(m)) as jlong)
    })
    .ok()
    .flatten()
    .unwrap_or(0)
}
#[no_mangle]
unsafe extern "system" fn Java_com_live2d_sdk_cubism_framework_model_RearMesh_destroy(
    _: *mut JNIEnv,
    _: jclass,
    h: jlong,
) {
    if h != 0 {
        drop(Box::from_raw(h as *mut ModelRuntime));
    }
}

fn update(m: &mut ModelRuntime, data: &mut [f32]) -> Option<()> {
    let n = m.parameter_ids().len();
    let parts = m.part_ids().len();
    let count = m.meshes().len();
    if data.len() < 3 + n + parts + count || data[..3] != [n as f32, parts as f32, count as f32] {
        return None;
    }
    let mut k = 3;
    for i in 0..n {
        m.set_parameter_by_index(i, data[k]);
        k += 1;
    }
    for i in 0..parts {
        m.set_part_opacity_by_index(i, data[k]);
        k += 1;
    }
    let sizes = k;
    k += count;
    m.update_meshes()?;
    for (i, mesh) in m.meshes().iter().enumerate() {
        if mesh.vertices().len() as f32 != data[sizes + i] {
            return None;
        }
        let out = data.get_mut(k..k + 8 + 2 * mesh.vertices().len())?;
        out[0] = mesh.opacity();
        out[1] = mesh.render_order() as f32;
        out[2..5].copy_from_slice(&mesh.multiply_color());
        out[5..8].copy_from_slice(&mesh.screen_color());
        for (xy, v) in out[8..].chunks_exact_mut(2).zip(mesh.vertices()) {
            xy.copy_from_slice(&v.position());
        }
        k += out.len();
    }
    (k == data.len()).then_some(())
}
#[no_mangle]
unsafe extern "system" fn Java_com_live2d_sdk_cubism_framework_model_RearMesh_step(
    env: *mut JNIEnv,
    _: jclass,
    h: jlong,
    buf: jobject,
) -> jboolean {
    let j = &**env;
    let n = j.GetDirectBufferCapacity.unwrap()(env, buf);
    let p = j.GetDirectBufferAddress.unwrap()(env, buf).cast::<f32>();
    if h == 0 || n <= 0 || n % 4 != 0 || p.is_null() || !p.is_aligned() {
        return 0;
    }
    let m = &mut *(h as *mut ModelRuntime);
    catch_unwind(AssertUnwindSafe(|| {
        update(m, std::slice::from_raw_parts_mut(p, n as usize / 4))
    }))
    .ok()
    .flatten()
    .is_some() as jboolean
}
