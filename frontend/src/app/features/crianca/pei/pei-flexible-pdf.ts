import { ExportFormat, renderDocument } from '../../../shared/document-export';
import type { PdfSection } from '../../../shared/document-pdf';
import { PEI_CATALOG, PeiBlocks, PeiDocument } from './pei-document';

function section(title: string, paragraphs: string[], blocks: PeiBlocks, level?: 2): PdfSection {
  return {
    title, level,
    paragraphs: [...paragraphs, ...(blocks.texts ?? []).map(text => text.trim()).filter(Boolean), ...(blocks.checks ?? []).filter(item => item.label.trim())
      .map(item => (item.checked ? '[X] ' : '[ ] ') + item.label.trim())],
    tables: (blocks.tables ?? []).filter(table => table.title.trim() || table.rows.some(row => row.some(cell => cell.trim()))),
  };
}

export function exportPei(
  document: PeiDocument, child: string, year: number, semester: number, format: ExportFormat,
) {
  const sections = document.topics.filter(topic => topic.enabled).flatMap(topic => {
    const definition = PEI_CATALOG.find(item => item.key === topic.key);
    const paragraphs = definition ? [
      ...definition.fields.filter(field => !topic.hiddenFields?.includes(field.key)).flatMap(field => {
        const value = topic.fields[field.key]?.trim();
        return value ? [field.label + '\n' + value] : [];
      }),
      ...definition.options.filter(option => topic.selected.includes(option.id)).map(option => '• ' + option.label),
    ] : [topic.hiddenFields?.includes('texto') ? '' : topic.fields['texto']?.trim()].filter((value): value is string => !!value);
    const title = topic.title.trim() || 'Parte do PEI';
    const main = section(title, paragraphs, topic);
    const children = (topic.subtopics ?? []).map(sub => section(sub.title, !sub.hideText && sub.text.trim() ? [sub.text.trim()] : [], sub, 2))
      .filter(item => item.paragraphs.length || item.tables?.length);
    if (!main.paragraphs.length && !main.tables?.length && !children.length) return [];
    return [main, ...children];
  });
  if (!sections.length) throw new Error('Preencha pelo menos um tópico para exportar o PEI.');
  return renderDocument(format, 'Plano Educacional Individualizado', `${child} · ${semester}º semestre de ${year}`, sections, true);
}
