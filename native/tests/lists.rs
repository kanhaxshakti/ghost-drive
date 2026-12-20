use adblock::lists::{FilterSet, ParseOptions};
use adblock::request::Request;
use adblock::Engine;

fn engine() -> (Engine, usize) {
    let dir = std::path::Path::new("../app/src/main/assets/gw2");
    let mut set = FilterSet::new(false);
    let mut n = 0usize;
    for f in ["easylist.txt", "easyprivacy.txt", "ubo-filters.txt", "ubo-privacy.txt", "adguard-base.txt", "indianlist.txt", "brave-specific.txt", "peter-lowe.txt"] {
        if let Ok(t) = std::fs::read_to_string(dir.join(f)) {
            n += t.lines().count();
            set.add_filter_list(t, ParseOptions::default());
        }
    }
    println!("PROOF list lines fed to engine: {}", n);
    (Engine::new_with_filter_set(set), n)
}

fn blocked(e: &Engine, url: &str, src: &str, ty: &str) -> bool {
    e.check_network_request(&Request::new(url, src, ty, "").unwrap()).should_block()
}

#[test]
fn real_lists() {
    let (e, n) = engine();
    assert!(n > 50_000, "too few rules: {}", n);
    let t1 = blocked(&e, "https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js", "https://example.com/", "script");
    let t2 = blocked(&e, "https://securepubads.g.doubleclick.net/gampad/ads?iu=1", "https://m.youtube.com/", "xmlhttprequest");
    let t3 = blocked(&e, "https://example.com/app.js", "https://example.com/", "script");
    let sels = e.url_cosmetic_resources("https://www.cnn.com/").hide_selectors.len();
    let sels2 = e.url_cosmetic_resources("https://www.theguardian.com/").hide_selectors.len();
    println!("PROOF googlesyndication adsbygoogle.js blocked={}", t1);
    println!("PROOF doubleclick xhr from m.youtube.com blocked={}", t2);
    println!("PROOF example.com/app.js blocked={} (must be false)", t3);
    println!("PROOF cosmetic selectors cnn.com={} theguardian.com={}", sels, sels2);
    assert!(t1 && t2 && !t3);
    assert!(sels + sels2 > 0);
}

#[test]
fn generic_id_class_hide() {
    let mut set = FilterSet::new(false);
    set.add_filter_list("###interads\n##.ad-banner\nexample.org#@##interads\n".to_string(), ParseOptions::default());
    let e = Engine::new_with_filter_set(set);
    let r = e.url_cosmetic_resources("https://canyoublockit.com/testing/");
    let sels = e.hidden_class_id_selectors(vec!["foo", "ad-banner"], vec!["interads"], &r.exceptions);
    println!("PROOF generic selectors for canyoublockit: {:?}", sels);
    assert!(sels.iter().any(|s| s == "#interads"));
    assert!(sels.iter().any(|s| s == ".ad-banner"));
    let r2 = e.url_cosmetic_resources("https://example.org/");
    let s2 = e.hidden_class_id_selectors(vec!["foo"], vec!["interads"], &r2.exceptions);
    assert!(!s2.iter().any(|s| s == "#interads"));
}
