// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.drawerdev.pathpocket.core;

import org.mapsforge.map.reader.MapFile;

import java.io.File;

/**
 * A map file whose names never carry a language mark. In a map made for several languages, a
 * place with no name of its own but one in English is stored as "en\bName", and MapFile (0.25.0)
 * returns that text as it is.
 */
public final class PlainNameMapFile extends MapFile {

    public PlainNameMapFile(File file) {
        super(file);
    }

    @Override
    protected String extractLocalized(String stored) {
        return withoutLanguageMark(super.extractLocalized(stored));
    }

    static String withoutLanguageMark(String name) {
        return name == null ? null : name.substring(name.indexOf('\b') + 1);
    }
}
