import { renderDocumentPdf } from '../../../shared/document-pdf';
import { PEI_CATALOG, PeiDocument } from './pei-document';

export function generateFlexiblePeiPdf(
  document: PeiDocument, child: string, year: number, semester: number,
) {
  const sections = document.topics.filter(topic => topic.enabled).flatMap(topic => {
    const definition = PEI_CATALOG.find(item => item.key === topic.key);
    const paragraphs = definition ? [
      ...definition.fields.flatMap(field => {
        const value = topic.fields[field.key]?.trim();
        return value ? [field.label + '\n' + value] : [];
      }),
      ...definition.options.filter(option => topic.selected.includes(option.id)).map(option => '• ' + option.label),
    ] : [topic.fields['texto']?.trim()].filter((value): value is string => !!value);
    return paragraphs.length ? [{ title: topic.title.trim() || 'Parte do PEI', paragraphs }] : [];
  });
  if (!sections.length) throw new Error('Preencha pelo menos um tópico para baixar o PEI.');
  return renderDocumentPdf('Plano Educacional Individualizado', `${child} · ${semester}º semestre de ${year}`, sections);
}
