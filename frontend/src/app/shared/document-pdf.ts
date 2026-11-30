import { PDFDocument, PDFFont, StandardFonts, rgb } from 'pdf-lib';

export interface PdfSection {
  title: string;
  paragraphs: string[];
  level?: 2;
  tables?: { title: string; columns: string[]; rows: string[][] }[];
}

export async function renderDocumentPdf(
  title: string, subtitle: string, sections: PdfSection[],
) {
  const pdf = await PDFDocument.create();
  pdf.setTitle(title);
  const regular = await pdf.embedFont(StandardFonts.Helvetica);
  const bold = await pdf.embedFont(StandardFonts.HelveticaBold);
  const width = 595.28;
  const height = 841.89;
  const margin = 48;
  const ink = rgb(0.13, 0.18, 0.23);
  const accent = rgb(0.10, 0.32, 0.38);
  let page = pdf.addPage([width, height]);
  let y = height - margin;

  function ensure(space: number) {
    if (y - space >= margin) return;
    page = pdf.addPage([width, height]);
    y = height - margin;
  }

  function write(text: string, font: PDFFont, size: number, color = ink) {
    for (const line of wrap(text, font, size, width - 2 * margin)) {
      ensure(size * 1.5);
      page.drawText(line, { x: margin, y: y - size, size, font, color });
      y -= size * 1.5;
    }
  }

  function writeTable(table: NonNullable<PdfSection['tables']>[number]) {
    const columnWidth = (width - 2 * margin) / table.columns.length;
    function row(cells: string[], header = false) {
      const font = header ? bold : regular;
      const lines = cells.map(cell => wrap(cell, font, 9, columnWidth - 12));
      const lineCount = Math.max(...lines.map(cell => cell.length));
      for (let first = 0; first < lineCount;) {
        ensure(20);
        const count = Math.min(lineCount - first, Math.floor((y - margin - 8) / 12));
        const rowHeight = count * 12 + 8;
        lines.forEach((cell, col) => {
          const x = margin + col * columnWidth;
          page.drawRectangle({ x, y: y - rowHeight, width: columnWidth, height: rowHeight,
            borderWidth: .5, borderColor: accent, ...(header ? { color: rgb(.91, .95, .96) } : {}) });
          cell.slice(first, first + count).forEach((line, index) => {
            page.drawText(line, { x: x + 6, y: y - 13 - index * 12, size: 9, font, color: ink });
          });
        });
        first += count;
        y -= rowHeight;
      }
    }
    ensure(50);
    if (table.title) write(table.title, bold, 11);
    row(table.columns, true);
    for (const cells of table.rows) row(cells);
    y -= 10;
  }

  write(title, bold, 25, accent);
  y -= 6;
  write(subtitle, regular, 11);
  y -= 18;
  for (const section of sections) {
    const headingSize = section.level === 2 ? 11 : 14;
    const headingHeight = wrap(section.title, bold, headingSize, width - 2 * margin).length * headingSize * 1.5;
    ensure(headingHeight + 24);
    write(section.title, bold, headingSize, accent);
    y -= 4;
    for (const paragraph of section.paragraphs) {
      write(paragraph, regular, 11);
      y -= 7;
    }
    for (const table of section.tables ?? []) writeTable(table);
    y -= 12;
  }
  const pages = pdf.getPages();
  pages.forEach((item, index) => item.drawText(`Página ${index + 1} de ${pages.length}`, {
    x: margin, y: 25, size: 8, font: regular, color: accent,
  }));
  return pdf.save();
}

function wrap(text: string, font: PDFFont, size: number, width: number): string[] {
  const supported = new Set(font.getCharacterSet());
  const clean = Array.from(text.normalize(), char => (
    char === '\n' || /\s/u.test(char) || supported.has(char.codePointAt(0)!) ? char : '?'
  )).join('');
  const lines: string[] = [];
  const fits = (line: string) => font.widthOfTextAtSize(line, size) <= width;
  for (const paragraph of clean.split(/\r?\n/)) {
    let line = '';
    for (const word of paragraph.trim().split(/\s+/)) {
      const candidate = line ? line + ' ' + word : word;
      if (fits(candidate)) {
        line = candidate;
        continue;
      }
      if (line) lines.push(line);
      line = '';
      for (const char of word) {
        if (line && !fits(line + char)) {
          lines.push(line);
          line = '';
        }
        line += char;
      }
    }
    lines.push(line);
  }
  return lines;
}
