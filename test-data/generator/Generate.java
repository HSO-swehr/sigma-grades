import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.openxml4j.opc.OPCPackage;
import org.apache.poi.poifs.crypt.EncryptionInfo;
import org.apache.poi.poifs.crypt.EncryptionMode;
import org.apache.poi.poifs.filesystem.POIFSFileSystem;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

/** Writes the Excel files for testing sigma by hand. The people are those of test_users.csv. */
public class Generate {
    record Student(String vorname, String nachname) {}

    /** A formula. Its value is calculated and stored, unless the file is written without values. */
    record Formula(String text) {}

    static final Map<Integer, Student> STUDENTS = new LinkedHashMap<>();
    static final String[] HEADERS = {"Matrikelnummer", "Vorname", "Nachname", "Bewertung"};
    static final int[] AI = {100001, 100002, 100003, 100004};
    static final int[] AKI = {100005, 100006, 100007};
    static final int[] WIN = {100008, 100009, 100010};
    static final int[] ALL = IntStream.rangeClosed(100001, 100010).toArray();

    static Path root;

    public static void main(String[] args) throws Exception {
        root = Path.of(args[0]);
        String[][] people = {
            {"Anna", "Ahorn"}, {"Jörg", "Süßkirsche"}, {"René", "Linde"}, {"Karl-Heinz", "Eiche"},
            {"Maria Luisa", "Buche"}, {"Ayşe", "Birke"}, {"Paul", "Fichte"}, {"Lena", "Kiefer"},
            {"Vera", "Schwarz-Erle"}, {"Tim", "Tanne"}};
        for (int i = 0; i < people.length; i++) {
            STUDENTS.put(100001 + i, new Student(people[i][0], people[i][1]));
        }
        valid();
        repeated();
        errors();
        catalog();
    }

    // Files that are accepted without a warning, one for each Pruefungsblock.

    static void valid() throws Exception {
        String d = "bewertungen/1-gueltig/";
        write(d + "privatrecht.xlsx", table(WIN, "1,7", "3,3", "krank"));
        // Numbers, also for the Matrikelnummer.
        write(d + "algorithmen-und-datenstrukturen.xlsx",
            numbers(table(ALL, 1.0, 1.3, 1.7, 2, 2.3, 2.7, 3, 3.3, 3.7, 4.0)));
        write(d + "software-engineering-1.xlsx", table(ALL,
            "4,3", "4,7", "5,0", "krank", "fehlt", "taeuschung", "Täuschung", "KRANK", "1.3", "2"));
        write(d + "betriebssysteme.xlsx", rows(HEADERS,
            row("100001", "ANNA", "ahorn", "1,0"),
            row("100002", "Joerg", "Suesskirsche", "2,3"),
            row("100003", "Rene", "Linde", "2,0"),
            row("100004", "Karl Heinz", "Eiche", "3,7"),
            row("100005", "Maria", "Buche", "1,3"),
            row("100006", "Ayse", "Birke", "5,0"),
            row("100007", "Fichte", "Paul", "2,7"),
            row("100008", "  Lena ", "Kiefer  ", "1,7"),
            row("100009", "Vera", "Schwarz Erle", "4,0"),
            row("100010", "Tim", "Tanne", "fehlt")));
        write(d + "anwendungsentwicklung.xlsx", table(ALL, "bestanden", "bestanden",
            "nicht bestanden", "krank", "Bestanden", "fehlt", "taeuschung", "bestanden",
            "Nicht bestanden", "bestanden"));
        write(d + "kuenstliche-intelligenz.xlsx", rows(
            new String[] {"Matrikelnummer", "Vorname", "Nachname", "Punkte", "Bewertung"},
            row(100005, new Formula("\"Maria\"&\" Luisa\""), "Buche", 91, grade(2)),
            row(100006, "Ayşe", "Birke", 72, grade(3)),
            row(100007, "Paul", "Fichte", 38, grade(4))));
        // The first value is 1.3 with an error of calculation as Excel stores it.
        write(d + "computer-vision.xlsx", rows(HEADERS,
            row(100005, "Maria Luisa", "Buche", 1.2999999999999998),
            row(),
            row(100006, "Ayşe", "Birke", 2.3000000000000003),
            row(),
            row(),
            row(100007, "Paul", "Fichte", 4)));
        write(d + "wirtschaftsinformatik-1.xlsx", table(WIN, "2,0", "1,3", "4,0"));
        write(d + "datenbanksysteme-2.xlsx", rows(
            new String[] {"Nr.", "NAME", "Vorname", "Matr.-Nr.", "E-Mail", "Note", "Bemerkung"},
            row(1, "Ahorn", "Anna", 100001, "aahorn@example.org", 1.7, null),
            row(2, "Süßkirsche", "Jörg", 100002, "jsuesskirsche@example.org", 2.7, "Raum B 104"),
            row(3, "Linde", "René", 100003, "rlinde@example.org", "krank", "Attest liegt vor"),
            row(4, "Eiche", "Karl-Heinz", 100004, "keiche@example.org", 5, null),
            row(5, "Kiefer", "Lena", 100008, "lkiefer@example.org", 1, null),
            row(6, "Schwarz-Erle", "Vera", 100009, "vschwarzerle@example.org", 3.3, null),
            row(7, "Tanne", "Tim", 100010, "ttanne@example.org", 3, null)),
            // Must be ignored: it contains an unknown person and an invalid Note.
            rows(HEADERS, row(999999, "Zweites", "Blatt", "9,9")));
        write(d + "programmieren-2.xlsx",
            table(ints(AI, AKI), "2,3", "3,0", "1,0", "5,0", "1,7", "2,0", "4,0"));
        write(d + "statistik.xlsx", table(WIN, "3,0", "2,7", "5,0"));
        write(d + "rechnernetze.xlsx",
            table(ints(AI, WIN), "1,3", "2,0", "3,7", "4,0", "2,3", "krank", "1,0"));
        write(d + "theoretische-informatik.xlsx",
            table(AI, "bestanden", "nicht bestanden", "bestanden", "krank"));
        write(d + "mathematik-1.xlsx",
            table(ints(AI, AKI), "2,7", "1,7", "4,0", "5,0", "1,3", "3,3", "2,0"));
        write(d + "webtechnologien.xlsx", table(ints(AI, WIN), "bestanden", "bestanden",
            "nicht bestanden", "bestanden", "krank", "bestanden", "bestanden"));
    }

    static Formula grade(int row) {
        return new Formula("IF(D" + row + ">=90,1.3,IF(D" + row + ">=70,2.7,5))");
    }

    // Several uploads to the same Pruefungsblock, and names that do not match.

    static void repeated() throws Exception {
        String d = "bewertungen/2-ablauf/";
        write(d + "datenbanken-1.xlsx", rows(HEADERS,
            person(100001, "1,3"), person(100002, "2,0"), person(100003, "3,7"),
            person(100004, "5,0"), person(100005, "1,0"), person(100006, "krank"),
            person(100007, "2,7"), person(100008, "4,0")));
        write(d + "datenbanken-2.xlsx", rows(HEADERS,
            person(100001, "1,3"), person(100002, "1,7"), person(100003, "3,7"),
            person(100004, "4,0"), person(100005, "1,0"), person(100006, "krank"),
            person(100008, "4,0"), person(100009, "2,3"), person(100010, "fehlt")));
        write(d + "datenbanken-3.xlsx", rows(HEADERS,
            person(100001, "1,3"), person(100002, "1,7"), person(100003, "3,7"),
            person(100004, "4,0"), row("100005", "Maria Luisa", "Hainbuche", "1,0"),
            person(100006, "krank"), person(100008, "4,0"), person(100009, "2,3")));
        // Two numbers are swapped, and the third person has another Vorname.
        write(d + "privatrecht-abweichende-namen.xlsx", rows(HEADERS,
            row("100009", "Lena", "Kiefer", "1,7"),
            row("100008", "Vera", "Schwarz-Erle", "3,3"),
            row("100010", "Sebastian", "Tanne", "krank")));
    }

    // Files that are rejected.

    static void errors() throws Exception {
        String d = "bewertungen/3-fehler/";
        write(d + "alle-fehler-in-zeilen.xlsx", rows(HEADERS,
            person(100001, "1,3"),
            row(999999, "Erika", "Esche", "2,0"),
            person(100002, "2,0"),
            person(100002, "2,3"),
            person(100003, "1,5"),
            person(100004, 1.34),
            person(100005, "bestanden"),
            person(100006, null),
            row(100007, null, "Fichte", "2,7"),
            row(null, "Lena", "Kiefer", "4,0"),
            person(100009, LocalDate.of(2027, 3, 1)),
            row(100010.5, "Tim", "Tanne", "1,0"),
            row(),
            person(100008, "sehr gut")));
        write(d + "spalte-fehlt.xlsx", rows(new String[] {"Vorname", "Nachname", "Bewertung"},
            row("Lena", "Kiefer", "1,7"), row("Vera", "Schwarz-Erle", "3,3")));
        write(d + "spalte-doppelt.xlsx", rows(
            new String[] {"Matrikelnummer", "Vorname", "Nachname", "Note", "Bewertung"},
            row("100008", "Lena", "Kiefer", "1,7", "1,7"),
            row("100009", "Vera", "Schwarz-Erle", "3,3", "3,0")));
        write(d + "keine-bewertung.xlsx", rows(HEADERS));
        List<Object[]> many = new ArrayList<>();
        many.add(HEADERS);
        for (int i = 0; i < 2001; i++) many.add(row(200000 + i, "Vorname", "Nachname", "2,0"));
        write(d + "2001-zeilen.xlsx", many);

        try (Workbook w = workbook(new XSSFWorkbook(), List.of(rows(HEADERS,
                person(100008, "1,7"),
                person(100009, new Formula("1+0.3")),
                person(100010, "4,0"))))) {
            save(d + "formel-ohne-wert.xlsx", w); // No value is calculated.
        }
        List<Object[]> valid = table(WIN, "1,7", "3,3", "krank");
        try (Workbook w = workbook(new HSSFWorkbook(), List.of(valid))) {
            save(d + "altes-format.xls", w);
        }
        StringBuilder csv = new StringBuilder(String.join(";", HEADERS) + "\r\n");
        for (Object[] r : valid.subList(1, 4)) {
            csv.append(String.join(";", Arrays.copyOf(r, r.length, String[].class))).append("\r\n");
        }
        Files.writeString(file(d + "textdatei.csv"), csv, StandardCharsets.UTF_8);
        encrypted(d + "mit-passwort.xlsx", valid);
        withPhoto(d + "groesser-als-5-mb.xlsx", valid);
    }

    static void encrypted(String name, List<Object[]> rows) throws Exception {
        ByteArrayOutputStream plain = new ByteArrayOutputStream();
        try (Workbook w = workbook(new XSSFWorkbook(), List.of(rows))) {
            w.write(plain);
        }
        try (POIFSFileSystem fs = new POIFSFileSystem()) {
            var encryptor = new EncryptionInfo(EncryptionMode.agile).getEncryptor();
            encryptor.confirmPassword("test");
            try (OPCPackage opc = OPCPackage.open(new ByteArrayInputStream(plain.toByteArray()));
                    OutputStream out = encryptor.getDataStream(fs)) {
                opc.save(out);
            }
            try (OutputStream out = Files.newOutputStream(file(name))) {
                fs.writeFilesystem(out);
            }
        }
    }

    /**
     * A usual file that is large only because of a picture. Nothing in it is compressed and the
     * picture has a single color, so the file takes little space in the history of git.
     */
    static void withPhoto(String name, List<Object[]> rows) throws Exception {
        BufferedImage image = new BufferedImage(1500, 1300, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        ImageWriter writer = ImageIO.getImageWritersByFormatName("png").next();
        ImageWriteParam uncompressed = writer.getDefaultWriteParam();
        uncompressed.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
        uncompressed.setCompressionQuality(1);
        try (ImageOutputStream out = ImageIO.createImageOutputStream(png)) {
            writer.setOutput(out);
            writer.write(null, new IIOImage(image, null, null), uncompressed);
        }
        try (Workbook w = workbook(new XSSFWorkbook(), List.of(rows))) {
            ClientAnchor anchor = w.getCreationHelper().createClientAnchor();
            anchor.setCol1(6);
            anchor.setRow1(1);
            anchor.setCol2(12);
            anchor.setRow2(20);
            int picture = w.addPicture(png.toByteArray(), Workbook.PICTURE_TYPE_PNG);
            w.getSheetAt(0).createDrawingPatriarch().createPicture(anchor, picture);
            ByteArrayOutputStream compressed = new ByteArrayOutputStream();
            w.write(compressed);
            Files.write(file(name), withoutCompression(compressed.toByteArray()));
        }
    }

    /** The same zip file, with entries that are only stored. */
    static byte[] withoutCompression(byte[] zip) throws Exception {
        ByteArrayOutputStream result = new ByteArrayOutputStream();
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip));
                ZipOutputStream out = new ZipOutputStream(result)) {
            for (ZipEntry entry = in.getNextEntry(); entry != null; entry = in.getNextEntry()) {
                byte[] content = in.readAllBytes();
                CRC32 crc = new CRC32();
                crc.update(content);
                ZipEntry stored = new ZipEntry(entry.getName());
                stored.setMethod(ZipEntry.STORED);
                stored.setSize(content.length);
                stored.setCrc(crc.getValue());
                out.putNextEntry(stored);
                out.write(content);
            }
        }
        return result.toByteArray();
    }

    // A list of Pruefungsbloecke, for the time after the first example list of the repository.

    static void catalog() throws Exception {
        String id = "7d2b5c1e-000%d-4a6f-9c3d-5e8a1b2c3d0%<d";
        write("pruefungsbloecke/3-nach-bewertungen.xlsx", rows(
            new String[] {
                "ID", "Datum", "Beginn", "Namen", "Prüfer*innen", "Art", "Studiengänge"},
            row(id.formatted(1), LocalDate.of(2027, 2, 15), LocalTime.of(9, 0),
                "Mathematik 1|Analysis", "gadler", "benotet", "AI-B,AKI-B"),
            row(id.formatted(2), LocalDate.of(2027, 2, 15), LocalTime.of(15, 0),
                "Mathematik 2", "gadler,mmeise", "benotet", "AI-B"),
            row(id.formatted(3), LocalDate.of(2027, 2, 16), LocalTime.of(8, 0),
                "Webtechnologien", "sfink,hhabicht", "unbenotet", "AI-B,AKI-B,WIN-B")));
    }

    // Helpers.

    static Object[] row(Object... values) {
        return values;
    }

    static Object[] person(int nummer, Object bewertung) {
        Student s = STUDENTS.get(nummer);
        return row("" + nummer, s.vorname(), s.nachname(), bewertung);
    }

    static List<Object[]> rows(Object[] headers, Object[]... rows) {
        List<Object[]> result = new ArrayList<>();
        result.add(headers);
        result.addAll(Arrays.asList(rows));
        return result;
    }

    static List<Object[]> table(int[] nummern, Object... bewertungen) {
        if (nummern.length != bewertungen.length) throw new IllegalArgumentException("length");
        List<Object[]> result = rows(HEADERS);
        for (int i = 0; i < nummern.length; i++) result.add(person(nummern[i], bewertungen[i]));
        return result;
    }

    static List<Object[]> numbers(List<Object[]> rows) {
        rows.stream().skip(1).forEach(r -> r[0] = Integer.valueOf((String) r[0]));
        return rows;
    }

    static int[] ints(int[] a, int[] b) {
        return IntStream.concat(Arrays.stream(a), Arrays.stream(b)).toArray();
    }

    @SafeVarargs
    static void write(String name, List<Object[]>... sheets) throws Exception {
        try (Workbook w = workbook(new XSSFWorkbook(), List.of(sheets))) {
            w.getCreationHelper().createFormulaEvaluator().evaluateAll();
            save(name, w);
        }
    }

    static Workbook workbook(Workbook w, List<List<Object[]>> sheets) {
        Font bold = w.createFont();
        bold.setBold(true);
        CellStyle header = w.createCellStyle();
        header.setFont(bold);
        Map<String, CellStyle> styles = new LinkedHashMap<>();
        for (List<Object[]> rows : sheets) {
            Sheet sheet = w.createSheet("Tabelle" + (w.getNumberOfSheets() + 1));
            for (int i = 0; i < rows.size(); i++) {
                Object[] values = rows.get(i);
                if (values.length == 0) continue;
                Row row = sheet.createRow(i);
                for (int c = 0; c < values.length; c++) {
                    if (values[c] == null) continue;
                    Cell cell = row.createCell(c);
                    set(cell, values[c], w, styles);
                    if (i == 0) cell.setCellStyle(header);
                }
            }
            int columns = rows.get(0).length;
            for (int c = 0; c < columns; c++) {
                boolean wide = List.of("ID", "Namen", "E-Mail").contains(rows.get(0)[c]);
                sheet.setColumnWidth(c, (wide ? 40 : 18) * 256);
            }
        }
        return w;
    }

    static void set(Cell cell, Object value, Workbook w, Map<String, CellStyle> styles) {
        String format = null;
        switch (value) {
            case String s -> {
                cell.setCellValue(s);
                format = "@";
            }
            case Double n -> {
                cell.setCellValue(n);
                if (n < 10 && n != 1.34) format = "0.0";
            }
            case Number n -> cell.setCellValue(n.doubleValue());
            case Formula f -> cell.setCellFormula(f.text());
            case LocalDate date -> {
                cell.setCellValue(date);
                // What Excel makes of the input 1.3 in a column for Noten.
                format = date.getDayOfMonth() == 1 ? "d. mmm" : "dd.mm.yyyy";
            }
            case LocalTime time -> {
                cell.setCellValue(time.toSecondOfDay() / 86400.0);
                format = "hh:mm";
            }
            default -> throw new IllegalArgumentException("" + value.getClass());
        }
        if (format != null) {
            String f = format;
            cell.setCellStyle(styles.computeIfAbsent(f, k -> {
                CellStyle style = w.createCellStyle();
                style.setDataFormat(w.createDataFormat().getFormat(k));
                return style;
            }));
        }
    }

    static Path file(String name) throws Exception {
        Path path = root.resolve(name);
        Files.createDirectories(path.getParent());
        return path;
    }

    static void save(String name, Workbook w) throws Exception {
        try (OutputStream out = Files.newOutputStream(file(name))) {
            w.write(out);
        }
    }
}
