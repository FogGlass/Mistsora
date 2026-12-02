fn main() {
    // Embed the product icon in the single-file launcher so Explorer and the taskbar
    // show Mistsora instead of a generic executable.
    if std::env::var("CARGO_CFG_TARGET_OS").as_deref() == Ok("windows") {
        let mut res = winres::WindowsResource::new();
        res.set_icon("../desktop/src/main/resources/branding/mistsora.ico");
        res.set("ProductName", "Mistsora");
        res.set("FileDescription", "Mistsora Setup");
        res.set("CompanyName", "Mistvithra");
        res.set("LegalCopyright", "Mistsora");
        if let Err(error) = res.compile() {
            println!("cargo:warning=icon embed skipped: {error}");
        }
    }
}
