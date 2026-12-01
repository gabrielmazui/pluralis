import { ExportFormat, renderDocument } from '../../../shared/document-export';
import type { PdfSection } from '../../../shared/document-pdf';

export interface Relatorio {
  inicio: string;
  fim: string;
  criadoPor: string;
  resultado: {
    modo: string;
    fontesResumidas: number;
    audiosSemTranscricao: number;
    observacoes: { tema?: string; texto: string }[];
    fontes: { id: string; data: string; autor: string; texto: string; audios: { texto: string | null }[] }[];
  };
}

const date = new Intl.DateTimeFormat('pt-BR', { timeZone: 'America/Sao_Paulo' });

export function exportReport(report: Relatorio, child: string, format: ExportFormat) {
  const { fontes, observacoes, fontesResumidas, audiosSemTranscricao } = report.resultado;
  const sourceDate = (value: string) => value.split('-').reverse().join('/');
  const subtitle = `${child} · ${date.format(new Date(report.inicio))} a ${date.format(new Date(report.fim))}\nGerado por ${report.criadoPor}`;
  if (observacoes.length) {
    const topics = new Map<string, PdfSection>();
    for (const item of observacoes) {
      const title = item.tema?.trim() || 'Síntese';
      const key = title.toLocaleLowerCase('pt-BR');
      const text = item.texto.trim();
      if (!text) continue;
      const section = topics.get(key) ?? {
        title: title.charAt(0).toLocaleUpperCase('pt-BR') + title.slice(1), paragraphs: [],
      };
      for (const paragraph of text.split(/\r?\n\s*\r?\n/).map(part => part.trim()).filter(Boolean)) {
        if (!section.paragraphs.includes(paragraph)) section.paragraphs.push(paragraph);
      }
      topics.set(key, section);
    }
    const sections = [...topics.values()];
    sections.push({
      title: 'Cobertura do resumo',
      paragraphs: [
        `Síntese gerada por IA online com base em ${fontesResumidas} de ${fontes.length} registros do período.`,
        ...(audiosSemTranscricao ? [`${audiosSemTranscricao} áudio(s) sem transcrição no momento da geração.`] : []),
      ],
    });
    return renderDocument(format, 'Resumo do período', subtitle, sections);
  }

  const notes = [`${fontes.length} registro(s) neste período. Textos e transcrições longos aparecem em trechos.`];
  if (audiosSemTranscricao) notes.push(`${audiosSemTranscricao} áudio(s) sem transcrição quando o relatório foi gerado.`);
  if (report.resultado.modo === 'ia_sem_resumo') {
    return renderDocument(format, 'Resumo indisponível', subtitle, [{
      title: 'Resumo do período',
      paragraphs: ['A tentativa anterior não produziu um resumo. Gere um novo resumo pela aba Documentos.'],
    }]);
  }
  const sections: PdfSection[] = [{ title: 'Sobre o relatório', paragraphs: notes }];
  for (const [index, fonte] of fontes.entries()) {
    sections.push({
      title: `Registro ${index + 1} · ${sourceDate(fonte.data)} · ${fonte.autor}`,
      paragraphs: [
        ...(fonte.texto ? [fonte.texto] : []),
        ...fonte.audios.map((audio, index) => `Áudio ${index + 1} · ${audio.texto || 'Sem transcrição disponível.'}`),
        ...(!fonte.texto && !fonte.audios.length ? ['Registro sem texto ou áudio transcrito.'] : []),
      ],
    });
  }
  return renderDocument(format, 'Relatório de registros', subtitle, sections);
}
