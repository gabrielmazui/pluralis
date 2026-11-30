import type { PdfSection } from './document-pdf';

export type ExportFormat = 'pdf' | 'docx';

export async function renderDocument(format: ExportFormat, title: string, subtitle: string, sections: PdfSection[]) {
  if (format === 'pdf') {
    const { renderDocumentPdf } = await import('./document-pdf');
    const bytes = await renderDocumentPdf(title, subtitle, sections);
    return new Blob([bytes as BlobPart], { type: 'application/pdf' });
  }

  const { Document, Packer, Paragraph, HeadingLevel, Table, TableRow, TableCell, WidthType, TextRun } = await import('docx');
  const paragraph = (text: string) => new Paragraph({
    children: text.split(/\r?\n/).map((line, index) => new TextRun({ text: line, break: index ? 1 : undefined })),
    spacing: { after: 120 },
  });
  return Packer.toBlob(new Document({
    title,
    sections: [{
      children: [
        new Paragraph({ text: title, heading: HeadingLevel.TITLE }),
        paragraph(subtitle),
        ...sections.flatMap(section => [
          new Paragraph({ text: section.title, heading: section.level === 2 ? HeadingLevel.HEADING_2 : HeadingLevel.HEADING_1 }),
          ...section.paragraphs.map(paragraph),
          ...(section.tables ?? []).flatMap(table => [
            ...(table.title ? [new Paragraph({ text: table.title, heading: HeadingLevel.HEADING_3 })] : []),
            new Table({
              width: { size: 100, type: WidthType.PERCENTAGE },
              rows: [table.columns, ...table.rows].map((row, index) => new TableRow({
                tableHeader: index === 0,
                children: row.map(cell => new TableCell({ children: [paragraph(cell)] })),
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
