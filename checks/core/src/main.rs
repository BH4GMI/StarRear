use mocari::ModelRuntime;
use std::{fs, path::Path};
macro_rules! loader {
    ($name:ident, $lib:ident) => {
        fn $name(data: &[u8]) -> Option<$lib::ModelRuntime> {
            use $lib::{ModelRuntime, json::Model3, moc3::*};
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
    };
}
loader!(load, mocari);
loader!(original, upstream);
fn check(path: &Path) -> Option<usize> {
    let data = fs::read(path).ok()?;
    let mut model = load(&data)?;
    let mut base = original(&data)?;
    base.update_meshes()?;
    model.update_meshes()?;
    let positions = |m: &ModelRuntime| {
        m.meshes()
            .iter()
            .flat_map(|mesh| mesh.vertices().iter().map(|v| v.position()))
            .collect::<Vec<_>>()
    };
    let before = positions(&model);
    if before.is_empty() || !before.iter().flatten().all(|x| x.is_finite()) {
        return None;
    }
    for i in 0..model.parameter_ids().len() {
        model.set_parameter_normalized_by_index(i, 0.5);
    }
    model.update_meshes()?;
    let after = positions(&model);
    if before.len() != after.len()
        || before == after
        || !after.iter().flatten().all(|x| x.is_finite())
    {
        return None;
    }
    for frame in 0..24 {
        for i in 0..model.parameter_ids().len() {
            if frame != 0 && frame % 8 != 0 && i % 7 != frame % 7 {
                continue;
            }
            let value = if frame == 0 {
                0.5
            } else {
                ((i * 37 + frame * 19) as f32).sin() * 0.9
            };
            model.set_parameter_normalized_by_index(i, value);
            base.set_parameter_normalized_by_index(i, value);
        }
        model.update_meshes()?;
        base.update_meshes()?;
        assert_eq!(model.meshes().len(), base.meshes().len());
        // Cold rebuilds verify the incremental opacity and order caches,
        // including blend channels that upstream 0.4.3 does not implement.
        if frame == 7 || frame == 23 {
            let mut cold = load(&data)?;
            for (i, &v) in model.parameter_values().iter().enumerate() {
                cold.set_parameter_by_index(i, v);
            }
            cold.update_meshes()?;
            for (a, b) in model.meshes().iter().zip(cold.meshes()) {
                assert_eq!(a.opacity(), b.opacity());
                assert_eq!(a.render_order(), b.render_order());
            }
        }
        for (mesh, old) in model.meshes().iter().zip(base.meshes()) {
            assert!(mesh.opacity().is_finite());
            assert_eq!(mesh.multiply_color(), old.multiply_color());
            assert_eq!(mesh.screen_color(), old.screen_color());
            assert_eq!(mesh.vertices().len(), old.vertices().len());
            for (v, w) in mesh.vertices().iter().zip(old.vertices()) {
                assert_eq!(v.position(), w.position());
                assert!(v.position().iter().all(|x| x.is_finite()));
            }
        }
    }
    Some(before.len())
}
#[cfg(target_os = "android")]
mod android;
fn main() {
    #[cfg(target_os = "android")]
    if let Some(path) = std::env::args().nth(1) {
        android::compare(&fs::read(path).unwrap());
        return;
    }
    let mut total = 0;
    let mut passed = 0;
    for dir in fs::read_dir("packs").unwrap().flatten() {
        let path = dir.path().join("model.moc3");
        if !path.is_file() {
            continue;
        }
        total += 1;
        if let Ok(Some(n)) = std::panic::catch_unwind(|| check(&path)) {
            passed += 1;
            println!("PASS {} {n} vertices", path.display());
        } else {
            eprintln!("FAIL {}", path.display());
        }
    }
    println!("{passed}/{total} models");
    assert!(total > 0 && total == passed)
}
