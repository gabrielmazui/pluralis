import { PeiBlocks } from './pei-document';

export interface PeiProposal extends PeiBlocks {
  id: string;
  alvo: string;
  titulo: string;
  texto: string;
  estado: 'pendente' | 'aceita' | 'recusada';
  modelo?: string;
}
export interface PeiSuggestionPage {
  iaDisponivel: boolean;
  revisaoAtual: number;
  lotes: { id: string; relatorioId: string; estado: 'pendente' | 'processando' | 'pronto' | 'falhou'; revisao: number; propostas: PeiProposal[] }[];
}
export interface PeiReport {
  id: string;
  inicio: string;
  fim: string;
  criadoPor: string;
  estado: string;
}
