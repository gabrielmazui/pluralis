export interface TermoPessoal {
  id: string;
  termo: string;
  definicao: string;
  criadoEm: string;
  atualizadoEm: string;
}

export interface Termo extends TermoPessoal {
  global: boolean;
  criadoPorId: string | null;
  criadoPorNome: string;
  editadoPorNome: string | null;
}

export interface TermoRequest {
  termo: string;
  definicao: string;
}
