import { PdfSection, renderDocumentPdf } from '../../../shared/document-pdf';

export interface Relatorio {
  inicio: string;
  fim: string;
  criadoPor: string;
  resultado: {
    modo: string;
    fontesResumidas: number;
    audiosSemTranscricao: number;
    observacoes: { texto: string }[];
    fontes: { id: string; data: string; autor: string; texto: string; audios: { texto: string | null }[] }[];
  };
}

const date = new Intl.DateTimeFormat('pt-BR', { timeZone: 'America/Sao_Paulo' });

export function generateReportPdf(report: Relatorio, child: string) {
  const { fontes, observacoes, fontesResumidas, audiosSemTranscricao } = report.resultado;
  const sourceDate = (value: string) => value.split('-').reverse().join('/');
  const subtitle = `${child} · ${date.format(new Date(report.inicio))} a ${date.format(new Date(report.fim))}\nGerado por ${report.criadoPor}`;
  if (observacoes.length) {
    const sections: PdfSection[] = [{
      title: 'Síntese',
      paragraphs: [...new Set(observacoes.map(item => item.texto.trim()).filter(Boolean))],
    }];
    sections.push({
      title: 'Cobertura do resumo',
      paragraphs: [
        `Síntese gerada por IA local com base em ${fontesResumidas} de ${fontes.length} registros do período.`,
        ...(audiosSemTranscricao ? [`${audiosSemTranscricao} áudio(s) sem transcrição no momento da geração.`] : []),
      ],
    });
    return renderDocumentPdf('Resumo do período', subtitle, sections);
  }

  const notes = [`${fontes.length} registro(s) neste período. Textos e transcrições longos aparecem em trechos.`];
  if (audiosSemTranscricao) notes.push(`${audiosSemTranscricao} áudio(s) sem transcrição quando o relatório foi gerado.`);
  if (report.resultado.modo === 'ia_sem_resumo') {
    return renderDocumentPdf('Resumo indisponível', subtitle, [{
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
  return renderDocumentPdf('Relatório de registros', subtitle, sections);
}
