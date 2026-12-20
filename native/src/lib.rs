// Ghost Web network and cosmetic filtering glue over the adblock-rust crate (MPL-2.0, https://github.com/brave/adblock-rust).
use adblock::lists::{FilterSet, ParseOptions};
use adblock::request::Request;
use adblock::Engine;
use jni::objects::{JClass, JString};
use jni::sys::{jboolean, jint, jstring};
use jni::JNIEnv;
use std::collections::HashSet;
use std::sync::{Mutex, RwLock};

static ENGINE: RwLock<Option<Engine>> = RwLock::new(None);
// last page's (url, exceptions, generichide) so repeated generic lookups do not redo the URL match
static LAST: Mutex<Option<(String, HashSet<String>, bool)>> = Mutex::new(None);

fn s(env: &mut JNIEnv, j: &JString) -> String {
    env.get_string(j).map(|x| x.into()).unwrap_or_default()
}

#[no_mangle]
pub extern "system" fn Java_com_ghostsensei_drive_ui_web_RustBlock_nativeInitFile(mut env: JNIEnv, _c: JClass, path: JString) -> jboolean {
    let p = s(&mut env, &path);
    let text = match std::fs::read_to_string(&p) { Ok(t) => t, Err(_) => return 0 };
    let mut set = FilterSet::new(false);
    set.add_filter_list(text, ParseOptions::default());
    let engine = Engine::new_with_filter_set(set);
    if let Ok(mut g) = ENGINE.write() { *g = Some(engine); return 1; }
    0
}

/// 0 = allow, 1 = block
#[no_mangle]
pub extern "system" fn Java_com_ghostsensei_drive_ui_web_RustBlock_nativeCheck(mut env: JNIEnv, _c: JClass, url: JString, source: JString, rtype: JString) -> jint {
    let u = s(&mut env, &url);
    let src = s(&mut env, &source);
    let t = s(&mut env, &rtype);
    let g = match ENGINE.read() { Ok(g) => g, Err(_) => return 0 };
    let e = match g.as_ref() { Some(e) => e, None => return 0 };
    let req = match Request::new(&u, &src, &t, "") { Ok(r) => r, Err(_) => return 0 };
    let r = e.check_network_request(&req);
    if r.should_block() { 1 } else { 0 }
}

/// Hide selectors for a page URL, separated by \u0001.
#[no_mangle]
pub extern "system" fn Java_com_ghostsensei_drive_ui_web_RustBlock_nativeCosmetic(mut env: JNIEnv, _c: JClass, url: JString) -> jstring {
    let u = s(&mut env, &url);
    let mut out = String::new();
    if let Ok(g) = ENGINE.read() {
        if let Some(e) = g.as_ref() {
            let r = e.url_cosmetic_resources(&u);
            let mut first = true;
            for sel in r.hide_selectors.iter().take(3000) {
                if !first { out.push('\u{1}'); }
                first = false;
                out.push_str(sel);
            }
        }
    }
    env.new_string(out).map(|x| x.into_raw()).unwrap_or(std::ptr::null_mut())
}

/// Generic (class / id based) hide selectors for the classes and ids seen on a page. Inputs and output separated by \u0001.
#[no_mangle]
pub extern "system" fn Java_com_ghostsensei_drive_ui_web_RustBlock_nativeGeneric(mut env: JNIEnv, _c: JClass, url: JString, classes: JString, ids: JString) -> jstring {
    let u = s(&mut env, &url);
    let cl = s(&mut env, &classes);
    let idl = s(&mut env, &ids);
    let mut out = String::new();
    if let Ok(g) = ENGINE.read() {
        if let Some(e) = g.as_ref() {
            let (exc, gh) = {
                let mut last = LAST.lock().unwrap_or_else(|p| p.into_inner());
                match last.as_ref() {
                    Some((lu, ex, gh)) if *lu == u => (ex.clone(), *gh),
                    _ => {
                        let r = e.url_cosmetic_resources(&u);
                        let v = (r.exceptions.clone(), r.generichide);
                        *last = Some((u.clone(), v.0.clone(), v.1));
                        v
                    }
                }
            };
            if !gh {
                let cs: Vec<&str> = cl.split('\u{1}').filter(|x| !x.is_empty()).take(4000).collect();
                let is: Vec<&str> = idl.split('\u{1}').filter(|x| !x.is_empty()).take(4000).collect();
                let sels = e.hidden_class_id_selectors(cs, is, &exc);
                let mut first = true;
                for sel in sels.iter().take(3000) {
                    if !first { out.push('\u{1}'); }
                    first = false;
                    out.push_str(sel);
                }
            }
        }
    }
    env.new_string(out).map(|x| x.into_raw()).unwrap_or(std::ptr::null_mut())
}
