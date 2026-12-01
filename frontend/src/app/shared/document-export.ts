import type { PdfSection } from './document-pdf';

export type ExportFormat = 'pdf' | 'docx';

export async function renderDocument(format: ExportFormat, title: string, subtitle: string, sections: PdfSection[], usePeiStyle = false) {
  if (format === 'pdf') {
    const { renderDocumentPdf } = await import('./document-pdf');
    const bytes = await renderDocumentPdf(title, subtitle, sections, usePeiStyle);
    return new Blob([bytes as BlobPart], { type: 'application/pdf' });
  }

  const { Document, Packer, Paragraph, HeadingLevel, Table, TableRow, TableCell, WidthType, TextRun, TableLayoutType } = await import('docx');
  const run = { font: 'Arial', size: 24, color: '000000' };
  const paragraph = (text: string, tableCell = false, bold = false) => new Paragraph({
    children: text.split(/\r?\n/).map((line, index) => new TextRun({ ...run, bold, text: line, break: index ? 1 : undefined })),
    spacing: { line: 360, after: tableCell ? 0 : 140 },
  });
  const heading = (text: string, level: typeof HeadingLevel[keyof typeof HeadingLevel], size: number) => new Paragraph({
    heading: level,
    children: [new TextRun({ ...run, text, size, bold: true })],
    spacing: { before: level === HeadingLevel.TITLE ? 0 : 200, after: 90 },
    keepNext: true,
  });
  const pageWidth = 11906;
  const margin = 960;
  const textWidth = pageWidth - 2 * margin;
  return Packer.toBlob(new Document({
    title,
    styles: { default: { document: { run } } },
    sections: [{
      properties: { page: { size: { width: pageWidth, height: 16838 }, margin: { top: margin, bottom: margin, left: margin, right: margin } } },
      children: [
        heading(title, HeadingLevel.TITLE, 48),
        paragraph(subtitle),
        ...sections.flatMap(section => [
          heading(section.title, section.level === 2 ? HeadingLevel.HEADING_2 : HeadingLevel.HEADING_1, section.level === 2 ? 24 : 28),
          ...section.paragraphs.map(text => paragraph(text)),
          ...(section.tables ?? []).flatMap(table => [
            ...(table.title ? [heading(table.title, HeadingLevel.HEADING_3, 24)] : []),
            new Table({
              width: { size: textWidth, type: WidthType.DXA },
              layout: TableLayoutType.FIXED,
              columnWidths: table.columns.map((_, index) => Math.floor((index + 1) * textWidth / table.columns.length)
                - Math.floor(index * textWidth / table.columns.length)),
              margins: { top: 90, bottom: 90, left: 120, right: 120 },
              rows: [table.columns, ...table.rows].map((row, index) => new TableRow({
                tableHeader: index === 0,
                children: row.map(cell => new TableCell({ children: [paragraph(cell, true, index === 0)] })),
              })),
            }),
          ]),
        ]),
      ],
    }],
  }));
}

export function downloadDocument(blob: Blob, filename: string) {
  const url = URL.createObjectURL(blob);
  const link = document.createElement('a');
  link.href = url;
  link.download = filename;
  link.click();
  setTimeout(() => URL.revokeObjectURL(url), 60_000);
}
