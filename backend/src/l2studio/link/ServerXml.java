// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.link;

import static l2studio.core.I18n.tr;

import l2studio.http.WebServer.ApiError;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Text-level edits of one {@code <item>} in a server items XML: only the touched attribute / line changes,
 * comments, order and indentation of the rest of the file stay byte-identical.
 */
final class ServerXml {

    /** [start, end) of the whole item element including leading indentation and the trailing newline. */
    static int[] itemBlock(String text, int id) {
        Matcher m = Pattern.compile("<item\\s+id=\"" + id + "\"[^>]*\\btype=\"[^\"]*\"[^>]*?(/?)>").matcher(text);
        if (!m.find()) throw new ApiError(404, tr("В файле нет <item id=\"{0}\">", id));
        int lineStart = text.lastIndexOf('\n', m.start()) + 1;
        // whole lines only when the item stands alone on them (normal Mobius formatting)
        int start = text.substring(lineStart, m.start()).isBlank() ? lineStart : m.start();
        int end;
        if (m.group(1).equals("/")) {
            end = m.end();
        } else {
            // depth-aware: capsuled_items etc. contain self-closing <item .../>, only non-self-closing open tags nest
            Matcher t = Pattern.compile("<item\\b[^>]*?(/?)>|</item>").matcher(text);
            t.region(m.end(), text.length());
            int depth = 1;
            end = -1;
            while (t.find()) {
                if (t.group().startsWith("</")) {
                    if (--depth == 0) {
                        end = t.end();
                        break;
                    }
                } else if (!"/".equals(t.group(1))) {
                    depth++;
                }
            }
            if (end < 0) throw new ApiError(500, tr("Не найден </item> для id {0}", id));
        }
        int nl = text.indexOf('\n', end);
        int lineEnd = nl < 0 ? text.length() : nl + 1;
        return new int[]{start, text.substring(end, lineEnd).isBlank() ? lineEnd : end};
    }

    static String esc(String v) {
        return v.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    static String indentOf(String block) {
        int i = 0;
        while (i < block.length() && (block.charAt(i) == '\t' || block.charAt(i) == ' ')) i++;
        return block.substring(0, i);
    }

    /** Child indentation inside the item: taken from an existing child line, else parent + one tab. */
    static String childIndent(String block) {
        Matcher m = Pattern.compile("\\n([\\t ]+)<").matcher(block);
        return m.find() ? m.group(1) : indentOf(block) + "\t";
    }

    static String nl(String text) {
        return text.contains("\r\n") ? "\r\n" : "\n";
    }

    static String setAttr(String block, String attr, String value) {
        Matcher m = Pattern.compile("(<item\\b[^>]*?\\b" + attr + "=\")([^\"]*)(\")").matcher(block);
        if (!m.find()) throw new ApiError(500, tr("У <item> нет атрибута {0}", attr));
        return block.substring(0, m.start(2)) + esc(value) + block.substring(m.end(2));
    }

    /** value null = remove the set. Only top-level sets of the item (not inside nested elements). */
    static String setSet(String block, String name, String value, String eol) {
        Matcher m = Pattern.compile("([\\t ]*)<set\\s+name=\"" + Pattern.quote(name) + "\"\\s+val=\"([^\"]*)\"\\s*/>[^\\n]*\\n?").matcher(block);
        if (m.find()) {
            if (value == null) return block.substring(0, m.start()) + block.substring(m.end());
            Matcher v = Pattern.compile("val=\"([^\"]*)\"").matcher(block);
            v.region(m.start(), m.end());
            if (!v.find()) throw new ApiError(500, tr("set {0}: нет val", name));
            return block.substring(0, v.start(1)) + esc(value) + block.substring(v.end(1));
        }
        if (value == null) return block;
        String line = childIndent(block) + "<set name=\"" + esc(name) + "\" val=\"" + esc(value) + "\" />" + eol;
        // after the last top-level <set>, else right after the opening tag
        Matcher last = Pattern.compile("[\\t ]*<set\\s[^>]*/>[^\\n]*\\n").matcher(block);
        int pos = -1;
        while (last.find()) pos = last.end();
        if (pos < 0) pos = block.indexOf('\n') + 1;
        return block.substring(0, pos) + line + block.substring(pos);
    }

    /** value null = remove the stat. Creates {@code <stats>} before {@code </item>} when missing. */
    static String setStat(String block, String type, String value, String eol) {
        Matcher m = Pattern.compile("([\\t ]*)<stat\\s+type=\"" + Pattern.quote(type) + "\"\\s*>([^<]*)</stat>[^\\n]*\\n?").matcher(block);
        if (m.find()) {
            if (value == null) return block.substring(0, m.start()) + block.substring(m.end());
            return block.substring(0, m.start(2)) + esc(value) + block.substring(m.end(2));
        }
        if (value == null) return block;
        String ci = childIndent(block);
        int close = block.indexOf("</stats>");
        if (close >= 0) {
            int lineStart = block.lastIndexOf('\n', close) + 1;
            return block.substring(0, lineStart) + ci + "\t<stat type=\"" + esc(type) + "\">" + esc(value) + "</stat>" + eol + block.substring(lineStart);
        }
        int end = block.lastIndexOf("</item>");
        int lineStart = block.lastIndexOf('\n', end) + 1;
        String stats = ci + "<stats>" + eol + ci + "\t<stat type=\"" + esc(type) + "\">" + esc(value) + "</stat>" + eol + ci + "</stats>" + eol;
        return block.substring(0, lineStart) + stats + block.substring(lineStart);
    }

    static String withId(String block, int newId) {
        return block.replaceFirst("<item(\\s+)id=\"\\d+\"", "<item$1id=\"" + newId + "\"");
    }

    /** The edited file must still be well-formed XML, otherwise the server would fail to load it. */
    static void validate(String text, String file) {
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            f.newDocumentBuilder().parse(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new ApiError(500, tr("{0}: после правки XML не читается ({1}). Файл НЕ изменён", file, e.getMessage()));
        }
    }

    static final String CUSTOM_HEADER = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>{EOL}"
            + "<!-- L2 Studio: items created with 'Create based on' -->{EOL}"
            + "<list xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\" xsi:noNamespaceSchemaLocation=\"../../../xsd/items.xsd\">{EOL}";

    /** Append an item block to a custom file (created if missing). */
    static String appendItem(String fileText, String block, String eol) {
        if (fileText == null || fileText.isBlank()) {
            return CUSTOM_HEADER.replace("{EOL}", eol) + block + "</list>" + eol;
        }
        int close = fileText.lastIndexOf("</list>");
        if (close < 0) throw new ApiError(500, tr("В custom-файле нет </list>"));
        int lineStart = fileText.lastIndexOf('\n', close) + 1;
        return fileText.substring(0, lineStart) + block + fileText.substring(lineStart);
    }
}
