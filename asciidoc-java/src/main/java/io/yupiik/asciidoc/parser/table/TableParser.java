/*
 * Copyright (c) 2020 - present - Yupiik SAS - https://www.yupiik.com
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 *  http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */
package io.yupiik.asciidoc.parser.table;

import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Table;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.engine.ParsingOptions;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.internal.Reader;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.engine.SourceStream;
import io.yupiik.asciidoc.parser.inline.InlineModel;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Stream;

import static java.util.Collections.nCopies;
import static java.util.stream.Collectors.joining;

/** Table grammar and layout. All row, span and source state is scoped to one invocation. */
public final class TableParser {
    private final TextScanner scanner;

    public TableParser(final TextScanner scanner) {
        this.scanner = scanner;
    }

    /** Services of the enclosing parse; cell parsing does not create another facade/session. */
    public record Context(Function<String, List<Table.ColumnSpec>> columns,
                          BiFunction<String, List<String>, Element> cells,
                          BiFunction<Element, Map<String, String>, Element> options,
                          BiConsumer<List<Element>, List<SourceSpan>> source,
            TableCellParser.Invocation sourcedCells) {
        public Context(final Function<String, List<Table.ColumnSpec>> columns,
                       final BiFunction<String, List<String>, Element> cells,
                       final BiFunction<Element, Map<String, String>, Element> options,
                       final BiConsumer<List<Element>, List<SourceSpan>> source) {
            this(columns, cells, options, source, null);
        }
    }

    public Table parse(final Reader reader, final Map<String, String> options,
                       final String token, final Context context) {
        final var tableOptions = new HashMap<>(options == null ? Map.of() : options);
        final var cols = tableOptions.get("cols"); // cols= gives no column, as asciidoctor
        final var columns = cols == null ? List.<Table.ColumnSpec>of() : context.columns().apply(cols);
        final var format = tableOptions.getOrDefault("format", "psv");
        final boolean csv = "csv".equals(format) || "tsv".equals(format);
        final boolean data = csv || "dsv".equals(format);
        final var configuredSeparator = tableOptions.get("separator");
        final var delimiter = configuredSeparator == null || configuredSeparator.isEmpty() ?
                ("tsv".equals(format) ? "\t" : (csv ? "," : ("dsv".equals(format) ? ":" : token.substring(0, 1)))) :
                ("\\t".equals(configuredSeparator) ? "\t" : configuredSeparator);

        final var lines = new ArrayList<String>();
        final var sourceTracking = reader.getSourceListener() == null ? null : new TableSourceTracking(reader);
        String next;
        boolean leadingComment = false;
        while ((next = reader.nextLine()) != null && !Objects.equals(token, next.trim())) {
            // Ruby's table reader consumes comments before cell styles (including literal/AsciiDoc) are applied.
            // A comment after a cell separator is still cell data; only physical table comment lines are skipped.
            if (reader.isCommentBlockDelimiter(next)) {
                leadingComment = !leadingComment;
                continue;
            }
            if (leadingComment || reader.isComment(next)) {
                continue;
            }
            // Ruby trims physical TSV lines before CSV decoding, including lines inside a quoted field.
            // Do not trim decoded fields: a quoted empty field is still an explicit cell.
            lines.add(!data || "tsv".equals(format) ? scanner.stripTrailingAscii(next) : next);
            if (sourceTracking != null) {
                sourceTracking.onKeptLine();
            }
        }

        // Implicit headers require the first physical row on one line followed immediately by a blank.
        // Keep this source distinction in the existing option projection; the renderer cannot recover it from cells.
        if (!hasOption(tableOptions, "header") && !hasOption(tableOptions, "noheader") && !lines.isEmpty()) {
            if (blankTableLine(lines.get(0), data, delimiter)) {
                tableOptions.put("noheader-option", "");
            } else if (lines.size() > 1 && blankTableLine(lines.get(1), data, delimiter)) {
                boolean continuation = false;
                if (!data) {
                    int boundary = 2;
                    while (boundary < lines.size() && lines.get(boundary).isEmpty()) {
                        boundary++;
                    }
                    if (boundary < lines.size()) {
                        final var line = lines.get(boundary);
                        final int separator = line.indexOf(delimiter);
                        continuation = !line.startsWith(delimiter) &&
                                (separator < 0 || parseCellSpec(scanner.stripLeadingAscii(line.substring(0, separator))) == null);
                    }
                }
                if (!continuation) {
                    tableOptions.put("header-option", "");
                }
            }
        }

        final var cells = new TableCells(columns, reader, sourceTracking, context, data);
        int firstLine = 0;
        while (firstLine < lines.size() && lines.get(firstLine).isEmpty()) {
            firstLine++;
        }
        if (data) {
            final int firstRecordEnd = parseData(lines, firstLine, delimiter, csv, cells, sourceTracking);
            if (firstRecordEnd > firstLine && !hasOption(options == null ? Map.of() : options, "header")) {
                tableOptions.remove("header-option");
            }
            if (!"tsv".equals(format) && !cells.row.isEmpty()) {
                cells.rows.add(cells.row);
            }
            // TSV follows Ruby's incomplete-row recovery; CSV/DSV retain their established Java policy.
            return new Table(cells.rows, Map.copyOf(tableOptions), recoveredColumns(cols, columns, cells.columnCount));
        }
        for (int i = firstLine; i < lines.size(); i++) {
            if (sourceTracking != null) {
                sourceTracking.onCellLine(i);
            }
            var line = lines.get(i);
            if (i > firstLine && line.isEmpty()) {
                line = null;
            } else if (line.startsWith(delimiter)) {
                line = line.substring(delimiter.length());
                cells.closeOpenCell(CellSpec.NONE);
            } else {
                final var start = line.indexOf(delimiter);
                final var spec = start < 0 ? null : parseCellSpec(scanner.stripLeadingAscii(line.substring(0, start)));
                if (spec != null) { // otherwise the line continues the open cell
                    cells.closeOpenCell(spec);
                    line = line.substring(start + delimiter.length());
                }
            }

            // the cells of one row are cut from the line walking its primary separators with an index advance instead of
            // taking a substring per separator, to avoid the quadratic allocations of the very wide rows of a large table.
            // a cell specifier is only parsed when its tail may be one, a specifier starting with a digit, a '.', one of
            // the <^> alignments or a style letter, so most plain-text cells skip the substring and the parseCellSpec() call.
            int offset = 0;
            while (true) {
                final int separator = line == null ? -1 : line.indexOf(delimiter, offset);
                if (separator < 0) {
                    if (line != null) {
                        cells.buffer.append(line, offset, line.length());
                    }
                    cells.buffer.append('\n');
                    cells.cellOpen = true;
                    break;
                }

                if (scanner.endsWithEscape(line, offset, separator)) { // escaped separator
                    cells.buffer.append(line, offset, separator - 1).append(delimiter);
                    offset = separator + delimiter.length();
                    if (offset == line.length()) {
                        cells.buffer.append('\n');
                        cells.cellOpen = true;
                        break;
                    }
                    continue;
                }

                final int blank = scanner.lastBlankCharIndex(line, offset, separator);
                final CellSpec spec;
                if (blank < 0 || (blank + 1 < separator && !scanner.isLikelyCellSpecFirstChar(line.charAt(blank + 1)))) {
                    spec = null; // the tail is plain text, it cannot be a specifier, skip the substring + parseCellSpec()
                } else {
                    spec = parseCellSpec(line.substring(blank + 1, separator));
                }
                if (spec == null) { // no specifier before the separator
                    cells.specs.add(CellSpec.NONE);
                    cells.buffer.append(line, offset, separator);
                } else {
                    final int textEnd = scanner.trailingBlanksStart(line, blank);
                    cells.specs.add(spec);
                    cells.buffer.append(line, offset, textEnd);
                }
                offset = separator + delimiter.length();
                if (offset == line.length()) {
                    line = null;
                }
                cells.closeCell(false);
            }

            if (cells.cellOpen) {
                if (i == lines.size() - 1) {
                    cells.closeCell(true);
                }
            } else {
                while (i + 1 < lines.size() && lines.get(i + 1).isEmpty()) {
                    i++;
                }
            }
        }
        if (!cells.row.isEmpty()) { // asciidoctor drops an incomplete last row with an error, its cells are kept here
            cells.rows.add(cells.row);
        }
        return new Table(cells.rows, Map.copyOf(tableOptions), recoveredColumns(cols, columns, cells.columnCount));
    }

    private List<Table.ColumnSpec> recoveredColumns(final String cols, final List<Table.ColumnSpec> columns,
                                                   final int inferredCount) {
        if (cols == null || !columns.isEmpty() || inferredCount <= 0) {
            return columns;
        }
        final var specs = cols.replace(" ", "");
        // Empty/zero column counts and accepted zero multipliers keep their established Java contract.
        // Only wholly rejected records need explicit equal columns; retain the original cols metadata.
        if (specs.isEmpty() || "0".equals(specs) || split(specs, specs.contains(",") ? ',' : ';').stream()
                .anyMatch(record -> parseColumnSpec(record) != null)) {
            return columns;
        }
        return nCopies(inferredCount, new Table.ColumnSpec(1, null, null, 1, null));
    }

    private boolean blankTableLine(final String line, final boolean data, final String delimiter) {
        return data ? line.isBlank() && !line.contains(delimiter) : line.isEmpty();
    }

    // CSV/TSV are records, not PSV rows with another separator. In particular a newline inside a quoted field
    // is data, and a terminal separator creates an empty field. Keep physical indices independently of decoded text.
    private int parseData(final List<String> lines, final int firstLine, final String delimiter, final boolean csv,
                           final TableCells cells, final TableSourceTracking source) {
        boolean quoted = false;
        boolean fieldStart = true;
        int startLine = firstLine;
        int firstRecordEnd = -1;
        for (int lineIndex = firstLine; lineIndex < lines.size(); lineIndex++) {
            final var line = lines.get(lineIndex);
            if (!quoted && cells.buffer.length() == 0 && line.isBlank() && !line.contains(delimiter)) {
                startLine = lineIndex + 1;
                continue;
            }
            boolean escapedEnd = false;
            for (int i = 0; i < line.length();) {
                final char ch = line.charAt(i);
                if (csv && ch == '"' && (quoted || fieldStart)) {
                    fieldStart = false;
                    if (quoted && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                        cells.buffer.append('"');
                        i += 2;
                    } else {
                        quoted = !quoted;
                        i++;
                    }
                } else if (!quoted && line.startsWith(delimiter, i)) {
                    closeDataCell(cells, source, startLine, lineIndex, false);
                    startLine = lineIndex;
                    fieldStart = true;
                    i += delimiter.length();
                } else if (!csv && ch == '\\' && line.startsWith(delimiter, i + 1)) {
                    cells.buffer.append(delimiter);
                    fieldStart = false;
                    i += delimiter.length() + 1;
                    escapedEnd = i == line.length();
                } else {
                    cells.buffer.append(ch);
                    if (!Character.isWhitespace(ch)) {
                        fieldStart = false;
                    }
                    i++;
                }
            }
            if ((quoted || escapedEnd) && lineIndex + 1 < lines.size()) {
                cells.buffer.append('\n');
            } else {
                closeDataCell(cells, source, startLine, lineIndex, true);
                if (firstRecordEnd < 0) {
                    firstRecordEnd = lineIndex;
                }
                quoted = false;
                fieldStart = true;
                startLine = lineIndex + 1;
            }
        }
        return firstRecordEnd;
    }

    private void closeDataCell(final TableCells cells, final TableSourceTracking source,
                               final int start, final int end, final boolean endOfRecord) {
        if (source != null) {
            source.cellStart = start;
            source.dataCellEnd = end;
        }
        cells.closeCell(endOfRecord);
    }

    private boolean hasOption(final Map<String, String> options, final String name) {
        if (options.containsKey(name + "-option")) {
            return true;
        }
        for (final var key : List.of("opts", "options")) {
            final var value = options.get(key);
            if (value == null) {
                continue;
            }
            int start = 0;
            while (start < value.length()) {
                final int comma = value.indexOf(',', start);
                final int end = comma < 0 ? value.length() : comma;
                if (name.equals(value.substring(start, end).trim())) {
                    return true;
                }
                start = end + 1;
            }
        }
        return false;
    }

    /**
     * Reads the {@code cols} attribute of a table as asciidoctor does: its records, separated by commas (or by semicolons
     * when there is no comma), are column specifiers, see {@link #parseColumnSpec(String)}. A record which is not one is
     * dropped, as asciidoctor does, and a number alone, {@code cols="3"}, is that many default columns, as {@code 3*}.
     *
     * @param cols the value of the {@code cols} attribute.
     * @return the specifier of each record, in order, each one with its multiplier as written.
     */
    // the index after the digits at from, from itself when there is none
    private int digitsEnd(final String value, final int from) {
        int i = from;
        while (i < value.length() && Character.isDigit(value.charAt(i))) {
            i++;
        }
        return i;
    }

    // a cell specifier, the text before a separator, as asciidoctor reads it: an optional span (2+, .3+, 2.3+) or
    // multiplier (2*), then the alignments and the style letter, for example 2.3+^.>a; null when the text is not one
    private CellSpec parseCellSpec(final String value) {
        final int length = value.length();
        int colspan = 1;
        int rowspan = 1;
        int repeat = 1;
        int i = 0;

        int j = digitsEnd(value, 0);
        final var first = value.substring(0, j);
        var second = "";
        if (j < length && value.charAt(j) == '.') {
            final int k = digitsEnd(value, j + 1);
            second = value.substring(j + 1, k);
            j = k;
        }
        if ((!first.isEmpty() || !second.isEmpty()) && j < length && (value.charAt(j) == '+' || value.charAt(j) == '*')) {
            if (value.charAt(j) == '+') {
                colspan = first.isEmpty() ? 1 : Integer.parseInt(first);
                rowspan = second.isEmpty() ? 1 : Integer.parseInt(second);
            } else {
                repeat = first.isEmpty() ? 1 : Integer.parseInt(first);
            }
            i = j + 1;
        }

        final int alignments = i;
        i = alignmentsEnd(value, alignments);
        final int alignmentsEnd = i;

        String style = null;
        if (i < length && value.charAt(i) >= 'a' && value.charAt(i) <= 'z') {
            style = cellStyle(value.charAt(i));
            i++;
        }
        return i == length ?
                new CellSpec(colspan, rowspan, repeat, halign(value, alignments, alignmentsEnd), valign(value, alignments, alignmentsEnd), style) :
                null;
    }

    // a record of cols, as asciidoctor reads it: an optional multiplier (2*), then the alignments, an optional width
    // (10, 10% or ~ for autowidth) and the style letter, for example 2*^.^10a; null when the record is not one
    private Table.ColumnSpec parseColumnSpec(final String value) {
        final int length = value.length();
        int multiplier = 1;
        int i = digitsEnd(value, 0);
        if (i > 0 && i < length && value.charAt(i) == '*') {
            multiplier = Integer.parseInt(value, 0, i, 10);
            i++;
        } else {
            i = 0; // digits without a star are the width, read after the alignments
        }

        final int alignments = i;
        i = alignmentsEnd(value, alignments);
        final int alignmentsEnd = i;

        int width = 1;
        if (i < length && value.charAt(i) == '~') {
            width = Table.ColumnSpec.AUTOWIDTH;
            i++;
        } else {
            final int digits = i;
            i = digitsEnd(value, digits);
            if (i > digits) {
                width = Integer.parseInt(value, digits, i, 10);
                if (i < length && value.charAt(i) == '%') {
                    i++;
                }
            }
        }

        String style = null;
        if (i < length && value.charAt(i) >= 'a' && value.charAt(i) <= 'z') {
            style = cellStyle(value.charAt(i));
            i++;
        }
        return i == length ?
                new Table.ColumnSpec(multiplier, halign(value, alignments, alignmentsEnd), valign(value, alignments, alignmentsEnd), width, style) :
                null;
    }

    // the alignments shared by the cell and the column specifiers, from the index given: the horizontal one (<, ^, >),
    // the vertical one (.<, .^, .>) or both (^.>); returns the index after them, the alignments themselves being read
    // from the characters by halign and valign, so a specifier allocates nothing here
    private int alignmentsEnd(final String value, final int from) {
        final int length = value.length();
        int i = from;
        if (i < length && isAlignment(value.charAt(i))) {
            i++;
            if (i < length && value.charAt(i) == '.') {
                i++;
                if (i < length && isAlignment(value.charAt(i))) {
                    i++;
                }
            }
        } else if (i + 1 < length && value.charAt(i) == '.' && isAlignment(value.charAt(i + 1))) {
            i += 2;
        }
        return i;
    }

    // the horizontal alignment of the alignments between from and end, null when they set none
    private String halign(final String value, final int from, final int end) {
        return from < end && value.charAt(from) != '.' ? alignment(value.charAt(from), "left", "center", "right") : null;
    }

    // the vertical alignment of the alignments between from and end, the marker after the dot, null when they set none
    private String valign(final String value, final int from, final int end) {
        if (end - from < 2) {
            return null;
        }
        final int dot = value.charAt(from) == '.' ? from : from + 1;
        return dot + 1 < end ? alignment(value.charAt(dot + 1), "top", "middle", "bottom") : null;
    }

    // asciidoctor's TableCellStyles; another lowercase letter is read but sets no style
    private String cellStyle(final char letter) {
        return switch (letter) {
            case 'a', 'd', 'e', 'h', 'l', 'm', 's' -> String.valueOf(letter);
            default -> null;
        };
    }

    private boolean isAlignment(final char marker) {
        return marker == '<' || marker == '^' || marker == '>';
    }

    private String alignment(final char marker, final String start, final String center, final String end) {
        return marker == '<' ? start : (marker == '^' ? center : end);
    }

    private record CellSpec(int colspan, int rowspan, int repeat, String halign, String valign, String style) {
        private static final CellSpec NONE = new CellSpec(1, 1, 1, null, null, null);
    }

    // the cells of a psv table put into rows by column count, as asciidoctor Table::ParserContext does
    private final class TableCells {
        private final List<Table.ColumnSpec> columns;
        private final Context context;
        private final boolean data;
        private final List<List<Element>> rows = new ArrayList<>();
        private final ArrayDeque<CellSpec> specs = new ArrayDeque<>();
        private final List<Integer> activeRowspans = new ArrayList<>(List.of(0));
        private final StringBuilder buffer = new StringBuilder();
        private List<Element> row = new ArrayList<>();
        private int columnCount;
        private int columnVisits;
        private int columnIndex; // the column specifier of the next cell, and the columns of it already filled
        private int columnUsed;
        private int lineNumber = -1;
        private boolean cellOpen;

        private final Reader parent;
        private final TableSourceTracking sourceTracking; // null without source listener

        private TableCells(final List<Table.ColumnSpec> columns, final Reader parent,
                           final TableSourceTracking sourceTracking, final Context context, final boolean data) {
            this.parent = parent;
            this.sourceTracking = sourceTracking;
            this.columns = columns;
            this.context = context;
            this.data = data;
            int count = 0;
            for (final var column : columns) {
                count += column.multiplier();
            }
            this.columnCount = count == 0 ? -1 : count;
        }

        // the specifier of the column the next cell fills, the cells being added in order, null when cols has none for it
        private Table.ColumnSpec nextColumn() {
            while (columnIndex < columns.size()) {
                final var column = columns.get(columnIndex);
                if (columnUsed < column.multiplier()) {
                    columnUsed++;
                    return column;
                }
                columnIndex++;
                columnUsed = 0;
            }
            return null;
        }

        private void closeOpenCell(final CellSpec next) {
            specs.add(next);
            if (cellOpen) {
                closeCell(true);
            }
            lineNumber++;
        }

        private void closeCell(final boolean endOfLine) {
            final var text = buffer.toString();
            buffer.setLength(0);
            final var spec = specs.isEmpty() ? CellSpec.NONE : specs.poll(); // no leading separator: asciidoctor recovers the same way
            if (sourceTracking != null) {
                sourceTracking.onCellClose();
            }
            for (int i = 1; i <= spec.repeat(); i++) {
                row.add(createCell(text, spec, nextColumn()));
                if (spec.rowspan() > 1) {
                    for (int r = 1; r < spec.rowspan(); r++) {
                        while (activeRowspans.size() <= r) {
                            activeRowspans.add(0);
                        }
                        activeRowspans.set(r, activeRowspans.get(r) + spec.colspan());
                    }
                }
                columnVisits += spec.colspan();
                final boolean rowFull = columnCount == -1 || columnVisits + activeRowspans.get(0) >= columnCount;
                if (rowFull && (columnCount != -1 || lineNumber > 0 || (endOfLine && i == spec.repeat()))) {
                    rows.add(row); // asciidoctor drops a row with more cells than columns, its cells are kept here
                    if (columnCount == -1) {
                        columnCount = columnVisits;
                    }
                    columnVisits = 0;
                    columnIndex = 0;
                    columnUsed = 0;
                    row = new ArrayList<>();
                    activeRowspans.remove(0);
                    if (activeRowspans.isEmpty()) {
                        activeRowspans.add(0);
                    }
                }
            }
            cellOpen = false;
        }

        private String styledContent(final String text, final boolean asciidoc) {
            if (scanner.getClass() != TextScanner.class) {
                final var trailing = scanner.stripTrailingAscii(text);
                int firstLine = 0;
                while (firstLine < trailing.length() && trailing.charAt(firstLine) == '\n') {
                    firstLine++;
                }
                return firstLine == 0 && asciidoc ? scanner.stripLeadingAscii(trailing) : trailing.substring(firstLine);
            }
            int end = text.length();
            while (end > 0 && cellWhitespace(text.charAt(end - 1))) {
                end--;
            }
            int start = 0;
            while (start < end && text.charAt(start) == '\n') {
                start++;
            }
            if (start == 0 && asciidoc) {
                while (start < end && cellWhitespace(text.charAt(start))) {
                    start++;
                }
            }
            return text.substring(start, end);
        }

        private boolean cellWhitespace(final char c) {
            return c == ' ' || c == '\t' || c == '\n' || c == '\r' || c == '\f' || c == 0x0b;
        }

        private Element createCell(final String text, final CellSpec spec, final Table.ColumnSpec column) {
            final var style = spec.style() != null ? spec.style() : (column == null ? null : column.style());
            final boolean ownsComments = "a".equals(style) || "l".equals(style) || "m".equals(style);
            final var cellText = ownsComments ? text : withoutLineComments(text);
            final String content;
            if ("a".equals(style) || "l".equals(style)) { // as asciidoctor: the leading line feeds go, the indentation of the first line stays
                content = styledContent(cellText, "a".equals(style));
            } else {
                content = cellText.trim();
            }
            // a cell with no style of its own gets the default one, "d", which parses the inline markup as asciidoctor does
            // Native readers take a defensive copy; external cell callbacks retain mutable lines.
            final var contentLines = context.sourcedCells() != null && !content.contains("\n") ? List.of(content) : splitLines(content);
            // A plain data field is one logical inline value, even when physically quoted across lines.
            // Pass its actual newlines intact through the facade's plain-inline fast path instead of spawning
            // a synthetic sub-reader that folds them and publishes a second, incorrectly based source event.
            final boolean plainData = data && !"a".equals(style) && !"l".equals(style) && !"m".equals(style) &&
                    contentLines.size() > 1 && plainCellLines(contentLines);
            final var parsedLines = plainData ? List.of(content) : contentLines;
            // Cell styles enclose each whole paragraph, including links and inline code, not just its Text leaves.
            // Parse once through the enclosing session to retain its callbacks and shared attribute/include context.
            final boolean styled = "e".equals(style) || "s".equals(style) || "m".equals(style);
            final int paragraphs = paragraphCount(contentLines);
            // Keep the existing Code representation for a plain, single monospace paragraph.
            final boolean plainMonospace = "m".equals(style) && paragraphs == 1 &&
                    plainCellLines(contentLines);
            final var parseStyle = styled && !plainMonospace ? "d" : (style == null ? "d" : style);
            final var parsed = context.sourcedCells() == null ? context.cells().apply(parseStyle, parsedLines) :
                    context.sourcedCells().parse(parseStyle, parsedLines,
                            sourceTracking == null ? List.of() : sourceTracking.contentOrigins(text, cellText, content, ownsComments, parsedLines.size()));
            final var element = styled && !plainMonospace && paragraphs > 0 ? styleCell(parsed, style, paragraphs) :
                    (!"a".equals(style) && !"l".equals(style) && !plainMonospace ? groupParagraphs(parsed, paragraphs) : parsed);

            final var cellOptions = new HashMap<String, String>();
            if ("a".equals(spec.style())) {
                cellOptions.put("table-cell-style", "a");
            }
            if (spec.colspan() > 1) {
                cellOptions.put("colspan", Integer.toString(spec.colspan()));
            }
            if (spec.rowspan() > 1) {
                cellOptions.put("rowspan", Integer.toString(spec.rowspan()));
            }
            if (spec.halign() != null) {
                cellOptions.put("halign", spec.halign());
            }
            if (spec.valign() != null) {
                cellOptions.put("valign", spec.valign());
            }
            final var cell = context.options().apply(element, cellOptions);
            if (sourceTracking != null) { // the documented cell-after-content notification
                context.source().accept(List.of(cell), List.of(sourceTracking.cellSpan(text, content, ownsComments)));
            }
            return cell;
        }
    }

    private int paragraphCount(final List<String> lines) {
        int count = 0;
        boolean inParagraph = false;
        for (final var line : lines) {
            if (line.isBlank()) {
                inParagraph = false;
            } else if (!inParagraph) {
                count++;
                inParagraph = true;
            }
        }
        return count;
    }

    private boolean plainCellLines(final List<String> lines) {
        for (final var line : lines) {
            if (!scanner.isPlainInlineCellText(line)) {
                return false;
            }
        }
        return true;
    }

    private Element groupParagraphs(final Element element, final int paragraphs) {
        if (paragraphs > 1 && element instanceof Paragraph group && group.children().size() == paragraphs) {
            return new Paragraph(group.children().stream()
                    .<Element>map(child -> child instanceof Paragraph paragraph && !InlineModel.isStyledSpan(paragraph) ?
                            child : new Paragraph(List.of(child), Map.of()))
                    .toList(), group.options());
        }
        return element;
    }

    private Element styleCell(final Element element, final String style, final int paragraphs) {
        final var textStyle = switch (style) {
            case "e" -> Text.Style.EMPHASIS;
            case "s" -> Text.Style.BOLD;
            default -> null;
        };
        if (paragraphs > 1 && element instanceof Paragraph group && group.children().size() == paragraphs) {
            // Explicit boundaries are needed even for a paragraph consisting of only one inline node.
            return new Paragraph(group.children().stream()
                    .<Element>map(child -> new Paragraph(List.of(styleParagraph(child, textStyle)), Map.of()))
                    .toList(), group.options());
        }
        return styleParagraph(element, textStyle);
    }

    private Element styleParagraph(final Element element, final Text.Style style) {
        if (style == null) {
            // Code cannot contain inline children. Keep them typed and hand this span to the renderer.
            return element instanceof Paragraph paragraph && !InlineModel.isStyledSpan(paragraph) ?
                    new Paragraph(paragraph.children(), ParsingOptions.retainCellStyle(
                            ParsingOptions.project(Map.of("table-cell-style", "m"), paragraph.options()), ParsingOptions.CellStyle.MONOSPACE)) :
                    new Paragraph(List.of(element), ParsingOptions.retainCellStyle(
                            Map.of("table-cell-style", "m"), ParsingOptions.CellStyle.MONOSPACE));
        }
        if (element instanceof Text text) {
            if (text.style().contains(style) || (style == Text.Style.EMPHASIS && text.style().contains(Text.Style.ITALIC))) {
                return text;
            }
            final var styles = new ArrayList<Text.Style>(text.style().size() + 1);
            styles.add(style);
            styles.addAll(text.style());
            return new Text(styles, text.value(), ParsingOptions.retainCellStyle(text.options(),
                    style == Text.Style.EMPHASIS ? ParsingOptions.CellStyle.EMPHASIS : ParsingOptions.CellStyle.STRONG));
        }
        if (element instanceof Paragraph paragraph) {
            if (!InlineModel.isStyledSpan(paragraph)) {
                return new Paragraph(paragraph.children(), ParsingOptions.retainCellStyle(
                        ParsingOptions.project(InlineModel.withStyleOption(style, paragraph.options()), paragraph.options()),
                        style == Text.Style.EMPHASIS ? ParsingOptions.CellStyle.EMPHASIS : ParsingOptions.CellStyle.STRONG));
            }
            if (paragraph.options().containsKey(style.name()) ||
                    (style == Text.Style.EMPHASIS && paragraph.options().containsKey(Text.Style.ITALIC.name()))) {
                return paragraph;
            }
        }
        return new Paragraph(List.of(element), InlineModel.withStyleOption(style, Map.of()));
    }

    // the lines of the table cells in the including reader, created only when it has a source listener
    private static final class TableSourceTracking {
        private final Reader parent;
        private final List<Integer> lineNumbers = new ArrayList<>(); // the number of each kept table line, the skipped ones making them differ from the index
        private final List<Integer> offsets = new ArrayList<>();
        private int currentLine; // index in the table lines of the line being read
        private int openCellStart = -1; // index of the line holding the separator of the open cell, -1 before the first cell line
        private int cellStart; // index of the line holding the separator of the cell being created
        private int dataCellEnd = -1;

        private TableSourceTracking(final Reader parent) {
            this.parent = parent;
        }

        private void onKeptLine() {
            lineNumbers.add(parent.getLineNumber() - 1);
            offsets.add(parent.getLineOffset() - 1);
        }

        private SourceSpan origin(final int line) {
            final int offset = offsets.get(line);
            if (parent instanceof TableCellReader cell) {
                return cell.span(offset + 1, offset + 1);
            }
            if (parent instanceof SourceStream.SourceReader source) {
                return source.span(lineNumbers.get(line), lineNumbers.get(line));
            }
            return new SourceSpan(parent.getFile(), lineNumbers.get(line), lineNumbers.get(line), "");
        }

        // Apply the same comment removal and leading trimming as the cell grammar, retaining the line indexes.
        // Quoting/separator decoding never changes the number of newlines in a field.
        private List<SourceSpan> contentOrigins(final String text, final String cellText, final String content,
                                                final boolean ownsComments, final int count) {
            if (content.isEmpty()) {
                return List.of(origin(cellStart));
            }
            final var kept = new ArrayList<Integer>();
            int line = 0;
            int from = 0;
            while (from <= text.length()) {
                final int newline = text.indexOf('\n', from);
                if (ownsComments || from == 0 || !text.startsWith("//", from) || text.startsWith("///", from)) {
                    kept.add(line);
                }
                if (newline < 0) {
                    break;
                }
                from = newline + 1;
                line++;
            }
            int leading = 0;
            int index = 0;
            // Only whitespace is stripped here; use the actual grammar result, not a search for content text.
            final int removed = cellText.length() - content.length();
            while (index < removed && index < cellText.length() && Character.isWhitespace(cellText.charAt(index))) {
                if (cellText.charAt(index) == '\n') {
                    leading++;
                }
                index++;
            }
            final var result = new ArrayList<SourceSpan>(count);
            for (int i = 0; i < count; i++) {
                result.add(origin(cellStart + kept.get(Math.min(leading + i, kept.size() - 1))));
            }
            return result;
        }

        // index: the table line the cells read now, the first call being the first line after the leading blank ones
        private void onCellLine(final int index) {
            currentLine = index;
            if (openCellStart < 0) {
                openCellStart = index;
            }
        }

        private void onCellClose() {
            if (dataCellEnd >= 0) {
                return;
            }
            cellStart = openCellStart;
            openCellStart = currentLine; // the specifier of the next cell was read on this line, right before this close
        }

        // the cell text as asciidoctor's Cell#getSource, with the lines of the table from the one of its separator
        private SourceSpan cellSpan(final String text, final String content, final boolean ownsComments) {
            if (dataCellEnd >= 0) {
                final var first = origin(cellStart);
                final var last = origin(dataCellEnd);
                final var span = new SourceSpan(first.file(), first.startLine(), last.endLine(), content);
                dataCellEnd = -1;
                return span;
            }
            final var first = origin(cellStart);
            final var last = origin(cellStart + lineFeedsBeforeLastContent(text, ownsComments));
            return new SourceSpan(first.file(), first.startLine(), last.endLine(), content);
        }

        // the number of lines the cell spans after the one of its separator, the trailing blank lines left out
        private int lineFeedsBeforeLastContent(final String text, final boolean ownsComments) {
            int line = 0;
            int lastContent = 0;
            int start = 0;
            while (start < text.length()) {
                final int newline = text.indexOf('\n', start);
                final int end = newline < 0 ? text.length() : newline;
                if (ownsComments || start == 0 || !text.startsWith("//", start) || text.startsWith("///", start)) {
                    for (int i = start; i < end; i++) {
                        if (!Character.isWhitespace(text.charAt(i))) {
                            lastContent = line;
                            break;
                        }
                    }
                }
                start = end + 1;
                line++;
            }
            return lastContent;
        }
    }

    public Table parseMarkdown(final Reader reader, final Map<String, String> options, final Context context) {
        final var headerLine = reader.nextLine().trim();
        final var separatorLine = reader.nextLine().trim();
        final var headerCells = parsePipeRow(headerLine);
        final var numCols = headerCells.size();

        // extract alignment from separator
        final var alignmentOptions = new ArrayList<String>();
        final var sepParts = split(separatorLine, '|');
        var sepIdx = 0;
        for (final var part : sepParts) {
            final var trimmed = part.trim();
            if (trimmed.isEmpty()) { continue; }
            if (sepIdx >= numCols) { break; }
            if (trimmed.startsWith(":") && trimmed.endsWith(":")) {
                alignmentOptions.add("^");
            } else if (trimmed.endsWith(":")) {
                alignmentOptions.add(">");
            } else if (trimmed.startsWith(":")) {
                alignmentOptions.add("<");
            } else {
                alignmentOptions.add("");
            }
            sepIdx++;
        }

        final var rows = new ArrayList<List<Element>>();
        // header row
        final var headerElements = new ArrayList<Element>(numCols);
        for (final var cell : headerCells) {
            headerElements.add(new Text(List.of(), cell.trim(), Map.of()));
        }
        rows.add(headerElements);

        // data rows
        String next;
        while ((next = reader.nextLine()) != null) {
            final var stripped = next.trim();
            if (stripped.isBlank() || stripped.equals(headerLine)) { break; }
            if (!stripped.startsWith("|")) { break; }
            final var cells = parsePipeRow(stripped);
            final var rowElements = new ArrayList<Element>(numCols);
            for (final var cell : cells) {
                rowElements.add(new Text(List.of(), cell.trim(), Map.of()));
            }
            rows.add(rowElements);
        }
        if (next != null) {
            reader.rewind();
        }

        final var hasAlignment = alignmentOptions.stream().anyMatch(Predicate.not(String::isEmpty));
        final var tableOptions = new LinkedHashMap<>(options == null ? Map.of() : options);
        final var cols = hasAlignment ? String.join(",", alignmentOptions) : Stream.generate(() -> "1").limit(numCols).collect(joining(","));
        tableOptions.put("cols", cols);
        tableOptions.put("header-option", "");
        return new Table(rows, TableSource.markdownOptions(tableOptions), context.columns().apply(cols));
    }

    private List<String> parsePipeRow(final String line) {
        final var cells = new ArrayList<String>();
        int last = 0;
        int idx = scanner.nextUnescapedMarkdown(line, '|', last);
        while (idx >= 0) {
            final var cell = line.substring(last, idx).trim();
            if (!cell.isEmpty()) {
                cells.add(cell.replace("\\|", "|"));
            }
            last = idx + 1;
            idx = scanner.nextUnescapedMarkdown(line, '|', last);
        }
        if (last < line.length()) {
            final var cell = line.substring(last).trim();
            if (!cell.isEmpty()) {
                cells.add(cell.replace("\\|", "|"));
            }
        }
        return cells;
    }

    public List<Table.ColumnSpec> columns(final String cols) {
        final var specs = cols.replace(" ", "");
        if (specs.isEmpty()) {
            return List.of();
        }
        if ((specs.length() == 1 || specs.charAt(0) != '0') && digitsEnd(specs, 0) == specs.length()) { // "03" is one column of width 3
            final int count = Integer.parseInt(specs);
            return count == 0 ? List.of() : List.of(new Table.ColumnSpec(count, null, null, 1, null));
        }
        final var columns = new ArrayList<Table.ColumnSpec>();
        for (final var record : split(specs, specs.contains(",") ? ',' : ';')) {
            final var column = parseColumnSpec(record);
            if (column != null && column.multiplier() > 0) { // 0*1 is no column, as asciidoctor
                columns.add(column);
            }
        }
        return columns;
    }

    private String withoutLineComments(final String text) {
        if (!text.contains("\n//")) {
            return text;
        }
        final var out = new StringBuilder(text.length());
        int start = 0;
        while (start < text.length()) {
            final int newline = text.indexOf('\n', start);
            final int end = newline < 0 ? text.length() : newline + 1;
            if (start == 0 || !text.startsWith("//", start) || text.startsWith("///", start)) {
                out.append(text, start, end);
            }
            start = end;
        }
        return out.toString();
    }

    private List<String> splitLines(final String value) {
        return split(value, '\n');
    }

    private List<String> split(final String value, final char separator) {
        final var result = new ArrayList<String>();
        int start = 0;
        for (int i = 0; i < value.length(); i++) {
            if (value.charAt(i) == separator) {
                result.add(value.substring(start, i));
                start = i + 1;
            }
        }
        result.add(value.substring(start));
        return result;
    }
}
