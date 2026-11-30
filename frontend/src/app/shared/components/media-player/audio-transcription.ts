import { HttpClient } from '@angular/common/http';
import { Component, computed, effect, inject, input, signal } from '@angular/core';
import { exhaustMap, Subject, takeUntil, takeWhile, timer } from 'rxjs';

interface Transcription {
  estado: 'nova' | 'pendente' | 'processando' | 'pronta' | 'falhou' | 'indisponivel';
  texto: string | null;
  motivo: 'limite' | 'invalido' | 'temporario' | null;
}

@Component({
  selector: 'app-audio-transcription',
  template: `
    @if (endpoint()) {
      <div class="mt-2">
        <button type="button" class="btn btn-ghost btn-xs text-primary gap-1" [attr.aria-expanded]="open()"
          (click)="toggle()">
          {{ open() ? 'Ocultar transcrição' : 'Transcrição' }}
        </button>
        @if (open()) {
          <section class="mt-1 rounded-xl border border-base-300 bg-base-100 p-3 text-sm text-base-content"
            aria-label="Transcrição do áudio">
            @if (error()) {
              <p role="alert">Não foi possível consultar a transcrição.</p>
              <button class="btn btn-ghost btn-xs mt-1" type="button" (click)="load()">Tentar novamente</button>
            } @else if (loading()) {
              <p role="status">Consultando transcrição…</p>
            } @else if (transcript(); as item) {
              @switch (item.estado) {
                @case ('nova') {
                  <button class="btn btn-outline btn-primary btn-sm" type="button" (click)="generate()">
                    Gerar transcrição
                  </button>
                }
                @case ('pendente') { <p role="status">Aguardando para transcrever…</p> }
                @case ('processando') { <p role="status">Transcrevendo áudio…</p> }
                @case ('pronta') {
                  @if (item.texto) {
                    <p class="whitespace-pre-wrap break-words">{{ item.texto }}</p>
                    <p class="mt-2 text-xs opacity-70">Transcrição automática. Pode conter erros.</p>
                  } @else {
                    <p>Nenhuma fala foi reconhecida neste áudio.</p>
                  }
                }
                @case ('falhou') {
                  @if (item.motivo === 'limite') {
                    <p>O áudio ultrapassa o limite de 15 minutos ou 50 MB.</p>
                  } @else if (item.motivo === 'invalido') {
                    <p>Não foi possível ler o áudio para transcrever.</p>
                  } @else {
                    <p>Não foi possível gerar a transcrição.</p>
                    <button class="btn btn-ghost btn-xs mt-1" type="button" (click)="generate()">Tentar novamente</button>
                  }
                }
                @case ('indisponivel') { <p>A geração de transcrições está desativada.</p> }
              }
            }
          </section>
        }
      </div>
    }
  `,
  host: { '(click)': '$event.stopPropagation()' },
})
export class AudioTranscriptionComponent {
  private readonly http = inject(HttpClient);
  private readonly cancel = new Subject<void>();
  readonly src = input.required<string>();
  readonly open = signal(false);
  readonly loading = signal(false);
  readonly error = signal(false);
  readonly transcript = signal<Transcription | null>(null);
  readonly endpoint = computed(() => {
    const url = new URL(this.src(), document.baseURI);
    return url.origin === location.origin && /^\/api\/uploads\/[^/]+$/.test(url.pathname)
      ? `${url.pathname}/transcricao`
      : null;
  });

  constructor() {
    effect(() => {
      this.endpoint();
      this.cancel.next();
      this.open.set(false);
      this.transcript.set(null);
      this.error.set(false);
      this.loading.set(false);
    });
  }

  toggle() {
    this.open.update(open => !open);
    if (this.open()) this.load();
    else this.cancel.next();
  }

  load() { this.fetch(false); }
  generate() { this.fetch(true); }

  private fetch(generate: boolean) {
    const url = this.endpoint();
    if (!url) return;
    this.cancel.next();
    this.loading.set(true);
    this.error.set(false);
    const request = generate ? this.http.post<Transcription>(url, null) : this.http.get<Transcription>(url);
    request.pipe(takeUntil(this.cancel)).subscribe({
      next: item => {
        this.loading.set(false);
        this.transcript.set(item);
        if (this.pending(item)) this.poll(url);
      },
      error: () => this.fail(),
    });
  }

  private poll(url: string) {
    timer(2500, 2500).pipe(
      exhaustMap(() => this.http.get<Transcription>(url)),
      takeWhile(item => this.pending(item), true),
      takeUntil(this.cancel),
    ).subscribe({ next: item => this.transcript.set(item), error: () => this.fail() });
  }

  private pending(item: Transcription) {
    return item.estado === 'pendente' || item.estado === 'processando';
  }

  private fail() {
    this.loading.set(false);
    this.error.set(true);
  }

  ngOnDestroy() {
    this.cancel.next();
    this.cancel.complete();
  }
}
