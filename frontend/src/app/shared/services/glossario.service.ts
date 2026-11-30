import { inject, Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { environment } from '../../../environments/environment.development';
import { Termo, TermoPessoal, TermoRequest } from '../models/glossario.models';

@Injectable({ providedIn: 'root' })
export class GlossarioService {
  private http = inject(HttpClient);
  private personalUrl = `${environment.apiUrl}/meu-glossario`;
  private base(criancaId: string) {
    return `${environment.apiUrl}/criancas/${criancaId}/glossario`;
  }

  list(criancaId: string) {
    return this.http.get<Termo[]>(this.base(criancaId));
  }

  create(criancaId: string, req: TermoRequest) {
    return this.http.post<Termo>(this.base(criancaId), req);
  }

  update(criancaId: string, termId: string, req: TermoRequest) {
    return this.http.put<Termo>(`${this.base(criancaId)}/${termId}`, req);
  }

  delete(criancaId: string, termId: string) {
    return this.http.delete<void>(`${this.base(criancaId)}/${termId}`);
  }

  listPersonal() {
    return this.http.get<TermoPessoal[]>(this.personalUrl);
  }

  savePersonal(request: TermoRequest, id?: string) {
    return id
      ? this.http.put<TermoPessoal>(`${this.personalUrl}/${id}`, request)
      : this.http.post<TermoPessoal>(this.personalUrl, request);
  }

  deletePersonal(id: string) {
    return this.http.delete<void>(`${this.personalUrl}/${id}`);
  }

  importPersonal(criancaId: string, termoIds: string[]) {
    return this.http.post<{ adicionados: number; ignorados: number }>(
      `${this.base(criancaId)}/importar`, { termoIds },
    );
  }
}
