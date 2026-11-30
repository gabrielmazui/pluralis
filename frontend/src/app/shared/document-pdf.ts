import { PDFDocument, PDFFont, StandardFonts, rgb } from 'pdf-lib';

export interface PdfSection {
  title: string;
  paragraphs: string[];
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

  write(title, bold, 25, accent);
  y -= 6;
  write(subtitle, regular, 11);
  y -= 18;
  for (const section of sections) {
    const headingHeight = wrap(section.title, bold, 14, width - 2 * margin).length * 21;
    ensure(headingHeight + 24);
    write(section.title, bold, 14, accent);
    y -= 4;
    for (const paragraph of section.paragraphs) {
      write(paragraph, regular, 11);
      y -= 7;
    }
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

export function downloadPdf(bytes: Uint8Array, filename: string) {
  const url = URL.createObjectURL(new Blob([bytes as BlobPart], { type: 'application/pdf' }));
  const link = document.createElement('a');
  link.href = url;
  link.download = filename;
  link.click();
  setTimeout(() => URL.revokeObjectURL(url), 60_000);
}
