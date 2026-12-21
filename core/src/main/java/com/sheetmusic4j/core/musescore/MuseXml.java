package com.sheetmusic4j.core.musescore;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.List;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.InputSource;

import com.sheetmusic4j.core.model.Fraction;

/** Reading helpers for the XML of a MuseScore file. */
final class MuseXml {

    private MuseXml() {
    }

    /** Parses the document and returns its root, with doctypes and external entities refused. */
    static Element parseRoot(byte[] xml) {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            return factory.newDocumentBuilder().parse(new InputSource(new ByteArrayInputStream(xml)))
                    .getDocumentElement();
        } catch (Exception e) {
            throw new MuseScoreException("Invalid MuseScore XML: " + e.getMessage(), e);
        }
    }

    static Element child(Element parent, String name) {
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element e && e.getTagName().equals(name)) {
                return e;
            }
        }
        return null;
    }

    /** The child elements called {@code name}, or all of them when {@code name} is null. */
    static List<Element> children(Element parent, String name) {
        List<Element> result = new ArrayList<>();
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element e && (name == null || e.getTagName().equals(name))) {
                result.add(e);
            }
        }
        return result;
    }

    static Element firstDescendant(Element parent, String name) {
        var list = parent.getElementsByTagName(name);
        return list.getLength() == 0 ? null : (Element) list.item(0);
    }

    /** The trimmed text of the child {@code name}, or null without it. */
    static String text(Element parent, String name) {
        Element e = child(parent, name);
        return e == null ? null : e.getTextContent().trim();
    }

    static int intOr(String value, int fallback) {
        try {
            return value == null ? fallback : Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    /** Parses {@code "3/8"} or {@code "-1/2"} (whole notes); zero when blank or malformed. */
    static Fraction fraction(String value) {
        if (value == null || value.isBlank()) {
            return Fraction.ZERO;
        }
        String[] parts = value.trim().split("/");
        try {
            long n = Long.parseLong(parts[0].trim());
            long d = parts.length > 1 ? Long.parseLong(parts[1].trim()) : 1;
            return d == 0 ? Fraction.ZERO : Fraction.of(n, d);
        } catch (NumberFormatException e) {
            return Fraction.ZERO;
        }
    }

    /** Visible text of a {@code <text>} element, markup removed. */
    static String plain(Element text) {
        if (text == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (Node n = text.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n.getNodeType() == Node.TEXT_NODE || n.getNodeType() == Node.CDATA_SECTION_NODE) {
                sb.append(n.getNodeValue());
            } else if (n instanceof Element e && !e.getTagName().equals("sym") && !e.getTagName().equals("font")) {
                sb.append(plain(e));
            }
        }
        return sb.toString().replace("&nbsp;", " ").trim();
    }

    static String firstNonBlank(String a, String b) {
        return a != null && !a.isBlank() ? a : b;
    }

    static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
