export interface Usuario {
  id: string;
  nome: string;
  email: string;
  tipoUsuario: 'profissional' | 'responsavel';
  especialidade: string | null;
  registroProfissional: string | null;
  fotoUrl: string | null;
  doisFatores: boolean;
  emailVerificado: boolean;
}

export interface AuthResponse {
  expiresIn: number;
  usuario: Usuario | null;
  desafioId: string | null;
  tiposConta?: Usuario['tipoUsuario'][];
}

export interface RegisterRequest {
  nome: string;
  email: string;
  senha: string;
  confirmarSenha: string;
  doisFatores?: boolean;
  tipoUsuario: 'profissional' | 'responsavel';
  especialidade?: string;
  registroProfissional?: string;
}

export interface LoginRequest {
  email: string;
  senha: string;
  lembrarDeMim?: boolean;
  tipoUsuario?: Usuario['tipoUsuario'];
}

export const ESPECIALIDADES_PROFISSIONAIS = [
  'Fonoaudiologia',
  'Terapia Ocupacional',
  'Psicologia',
  'Psicopedagogia',
  'Pedagogia',
  'Fisioterapia',
  'Medicina',
  'Enfermagem',
] as const;
