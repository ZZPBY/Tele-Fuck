package com.tele.fuck.ui;

import android.content.Context;

import com.tele.fuck.core.Version;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/** 读取并解析 {@code res/raw/changelog.txt}（构建时由 CHANGELOG.md 生成）。 */
public final class ChangelogData {

    public static final class Section {
        public final String version;
        public final List<String> lines = new ArrayList<>();

        Section(String version) {
            this.version = version;
        }
    }

    private ChangelogData() {
    }

    public static List<Section> load(Context context) {
        List<Section> sections = new ArrayList<>();
        String text = read(context);
        if (text == null) {
            Section fallback = new Section(Version.MODULE_VERSION);
            fallback.lines.add("（这个构建里没有内置更新日志）");
            sections.add(fallback);
            return sections;
        }
        Section current = null;
        for (String raw : text.split("\\r?\\n")) {
            String line = raw.trim();
            if (line.startsWith("## ")) {
                current = new Section(line.substring(3).trim());
                sections.add(current);
            } else if (current != null && line.startsWith("- ")) {
                current.lines.add(line.substring(2).trim());
            }
        }
        if (sections.isEmpty()) {
            Section fallback = new Section(Version.MODULE_VERSION);
            fallback.lines.add("（这个构建里没有内置更新日志）");
            sections.add(fallback);
        }
        return sections;
    }

    public static String read(Context context) {
        try {
            int id = context.getResources().getIdentifier("changelog", "raw", context.getPackageName());
            if (id == 0) {
                return null;
            }
            InputStream in = context.getResources().openRawResource(id);
            try {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                int read;
                while ((read = in.read(buffer)) > 0) {
                    out.write(buffer, 0, read);
                }
                return new String(out.toByteArray(), "UTF-8");
            } finally {
                in.close();
            }
        } catch (Throwable ignored) {
            return null;
        }
    }
}
