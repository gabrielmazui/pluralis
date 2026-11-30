import { DatePipe } from '@angular/common';
import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Component, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed, toObservable } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { EMPTY, catchError, distinctUntilChanged, exhaustMap, filter, firstValueFrom, map, switchMap, timer } from 'rxjs';
import { environment } from '../../../../environments/environment.development';
import { CriancaStateService } from '../crianca-state.service';
import type { Relatorio } from './relatorio-pdf';

interface Resumo {
  id: string;
  meses: number;
  inicio: string;
  fim: string;
  expiraEm: string;
  estado: 'pendente' | 'processando' | 'pronto' | 'falhou';
  erro: string | null;
  criadoPor: string;
}

interface Listagem {
  podeGerar: boolean;
  iaDisponivel: boolean;
  retencaoDias: number;
  relatorios: Resumo[];
}

@Component({
  imports: [DatePipe, FormsModule, RouterLink],
  templateUrl: './documentos.html',
  styleUrl: './documentos.css',
  host: { class: 'flex flex-col flex-1 min-h-0 overflow-y-auto' },
})
export class DocumentosComponent {
  private http = inject(HttpClient);
  private state = inject(CriancaStateService);
  child = computed(() => this.state.current());
  private url = computed(() => {
    const id = this.child()?.id;
    return id ? `${environment.apiUrl}/criancas/${id}/relatorios` : '';
  });
  private refreshCounter = signal(0);
  private request = computed(() => ({ url: this.url(), revision: this.refreshCounter() }));
  private listingData = signal<{ url: string; data: Listagem } | null>(null);
  listing = computed(() => {
    const current = this.listingData();
    return current?.url === this.url() ? current.data : null;
  });
  busy = signal(false);
  error = signal('');
  months = 1;
  useAi = true;
  active = computed(() => this.listing()?.relatorios.some(report => (
    report.estado === 'pendente' || report.estado === 'processando'
  )));
  states: Record<Resumo['estado'], string> = {
    pendente: 'Aguardando geração', processando: 'Gerando relatório', pronto: 'Disponível', falhou: 'Falha na geração',
  };

  constructor() {
    toObservable(this.request).pipe(
      distinctUntilChanged((a, b) => a.url === b.url && a.revision === b.revision),
      switchMap(({ url }) => {
        if (!url) return EMPTY;
        return timer(0, 3500).pipe(
          filter(tick => tick % 9 === 0 || !this.listing() || !!this.active()),
          exhaustMap(() => this.http.get<Listagem>(url).pipe(catchError(() => {
            this.error.set('Não foi possível consultar os relatórios.');
            return EMPTY;
          }), map(data => ({ url, data })))),
        );
      }),
      takeUntilDestroyed(),
    ).subscribe(listing => this.listingData.set(listing));
  }

  refresh() {
    this.error.set('');
    this.refreshCounter.update(value => value + 1);
  }

  async generate() {
    await this.run(async url => {
      await firstValueFrom(this.http.post(url, { meses: this.months, usarIa: this.useAi && this.listing()?.iaDisponivel }));
      this.refresh();
    }, 'Não foi possível solicitar o relatório.');
  }

  async remove(report: Resumo) {
    if (!confirm('Excluir este relatório para toda a equipe profissional?')) return;
    await this.run(async url => {
      await firstValueFrom(this.http.delete(url + '/' + report.id));
      this.refresh();
    }, 'Não foi possível excluir o relatório.');
  }

  async download(report: Resumo) {
    const child = this.child()?.nome ?? '';
    await this.run(async url => {
      const detail = await firstValueFrom(this.http.get<Relatorio>(url + '/' + report.id));
      const { generateReportPdf } = await import('./relatorio-pdf');
      const { downloadPdf } = await import('../../../shared/document-pdf');
      downloadPdf(await generateReportPdf(detail, child), 'relatorio-' + report.fim.slice(0, 10) + '.pdf');
    }, 'Não foi possível baixar o relatório.');
  }

  private async run(action: (url: string) => Promise<void>, fallback: string) {
    if (this.busy() || !this.url()) return;
    this.busy.set(true);
    this.error.set('');
    try {
      await action(this.url());
    } catch (error) {
      this.error.set(error instanceof HttpErrorResponse ? error.error?.message || fallback : fallback);
    } finally {
      this.busy.set(false);
    }
  }
}
