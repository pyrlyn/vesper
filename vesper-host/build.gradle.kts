// What both apps draw with that no graphics API owns: the palette, the frame turned into quads, the
// glyph atlas's layout and cache, and the bitmaps that fill it.
plugins {
    id("vesper.library")
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(projects.vesperTerm)
            // Settings are the config's types, so both hosts map them the same way.
            api(projects.vesperConfig)
            implementation(projects.vesperUnicode)
            // Whether a linked path is a directory, a file or missing.
            implementation(libs.okio)
        }
    }
}
