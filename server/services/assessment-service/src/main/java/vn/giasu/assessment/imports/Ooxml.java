package vn.giasu.assessment.imports;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import vn.giasu.common.web.ApiException;

/** The XML parts of a Word file, within limits: the file comes from outside and may be made to fill the memory. */
final class Ooxml {
    /** name: "w:p" of Word, "m:f" of formulas, without a prefix for all others. */
    static final class Node {
        final String name;
        final Map<String, String> attributes = new HashMap<>(4);
        final List<Node> children = new ArrayList<>(2);
        String text = "";

        private Node(String name) { this.name = name; }

        String val() { return attributes.get("val"); }
        Node child(String name) { return children.stream().filter(c -> c.name.equals(name)).findFirst().orElse(null); }
        String val(String child) { Node c = child(child); return c == null ? null : c.val(); }
        Stream<Node> all(String name) { return children.stream().filter(c -> c.name.equals(name)); }
        boolean holds(String name) { return first(name) != null; }

        /** Anywhere below. */
        Node first(String name) {
            for (Node c : children) {
                Node found = c.name.equals(name) ? c : c.first(name);
                if (found != null) return found;
            }
            return null;
        }
    }

    private static final int MAX_PART = 20 * 1024 * 1024, MAX_MEDIA = 60 * 1024 * 1024, MAX_ENTRIES = 2_000, MAX_DEPTH = 200, MAX_NODES = 400_000;
    /** All that is read; a real document spends most of its attributes on fonts and revision numbers. */
    private static final Set<String> ATTRIBUTES = Set.of("val", "numId", "abstractNumId", "ilvl", "styleId", "type", "embed", "link", "id", "descr", "default", "char", "font", "fill",
            "Id", "Target", "TargetMode", "uri", "ProgID", "fldCharType");
    private static final Logger log = LoggerFactory.getLogger(Ooxml.class);
    private static final XMLInputFactory FACTORY = XMLInputFactory.newFactory();
    static {
        FACTORY.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        FACTORY.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        FACTORY.setProperty(XMLInputFactory.IS_COALESCING, true);
    }

    private Ooxml() {}

    static ApiException broken(String why) { return new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "DOCX_BROKEN", "Không đọc được tệp Word này: " + why); }

    /** The parts with these names. */
    static Map<String, byte[]> parts(byte[] zip, Predicate<String> wanted, boolean media) {
        Map<String, byte[]> parts = new HashMap<>();
        int entries = 0, total = 0;
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip))) {
            for (ZipEntry e; (e = in.getNextEntry()) != null; ) {
                if (++entries > MAX_ENTRIES) throw broken("tệp có quá nhiều phần");
                if (!wanted.test(e.getName())) continue;
                int limit = media ? MAX_MEDIA - total : MAX_PART;
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                for (int n; (n = in.read(buffer)) > 0; ) {
                    if (out.size() + n > limit) throw broken("nội dung quá lớn");
                    out.write(buffer, 0, n);
                }
                total += out.size();
                parts.put(e.getName(), out.toByteArray());
            }
        } catch (IOException | IllegalArgumentException e) {
            throw broken("tệp bị hỏng");
        }
        return parts;
    }

    /** The whole part; null when the file has none. */
    static Node tree(byte[] xml) {
        if (xml == null) return null;
        Node[] root = new Node[1];
        read(xml, null, n -> root[0] = n);
        return root[0];
    }

    /** The children of this element one after the other, so a long document is never in memory as a whole. */
    static void each(byte[] xml, String parent, Consumer<Node> child) { read(xml, parent, child); }

    private static void read(byte[] xml, String parent, Consumer<Node> found) {
        try {
            XMLStreamReader in = FACTORY.createXMLStreamReader(new ByteArrayInputStream(xml));
            boolean inside = parent == null;
            while (in.hasNext()) {
                int event = in.next();
                if (event == XMLStreamConstants.DTD) throw broken("tệp có phần khai báo không được phép");
                if (event == XMLStreamConstants.START_ELEMENT) {
                    if (inside) found.accept(node(in));
                    else inside = name(in).equals(parent);
                } else if (event == XMLStreamConstants.END_ELEMENT && parent != null && name(in).equals(parent)) return;
            }
        } catch (XMLStreamException | RuntimeException e) {
            if (e instanceof ApiException a) throw a;
            log.warn("A Word file could not be read", e);
            throw broken("nội dung bên trong bị hỏng");
        }
    }

    private static Node node(XMLStreamReader in) throws XMLStreamException {
        List<Node> open = new ArrayList<>();
        for (int nodes = 0; ; in.next()) {
            switch (in.getEventType()) {
                case XMLStreamConstants.START_ELEMENT -> {
                    if (++nodes > MAX_NODES || open.size() >= MAX_DEPTH) throw broken("nội dung quá phức tạp");
                    Node n = new Node(name(in));
                    for (int i = 0; i < in.getAttributeCount(); i++) if (ATTRIBUTES.contains(in.getAttributeLocalName(i))) n.attributes.put(in.getAttributeLocalName(i), in.getAttributeValue(i));
                    if (!open.isEmpty()) open.getLast().children.add(n);
                    open.add(n);
                }
                case XMLStreamConstants.CHARACTERS, XMLStreamConstants.SPACE, XMLStreamConstants.CDATA -> {
                    Node n = open.getLast();
                    if (n.name.endsWith(":t") || n.name.equals("w:instrText")) n.text += in.getText();
                }
                case XMLStreamConstants.END_ELEMENT -> {
                    Node n = open.removeLast();
                    if (open.isEmpty()) return n;
                }
                default -> {}
            }
        }
    }

    private static String name(XMLStreamReader in) {
        String space = in.getNamespaceURI() == null ? "" : in.getNamespaceURI(), local = in.getLocalName();
        return space.contains("/wordprocessingml/") && !space.contains("Drawing") && !space.contains("Shape") ? "w:" + local : space.endsWith("/math") ? "m:" + local : local;
    }
}
