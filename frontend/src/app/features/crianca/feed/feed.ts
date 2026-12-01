import { ConfirmationService } from '../../../shared/services/confirmation.service';
import { PrivateMediaDirective } from '../../../shared/components/private-media.directive';
import { Component, inject, signal, computed, ElementRef, AfterViewInit } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { toObservable, takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { distinctUntilChanged, filter, switchMap } from 'rxjs';
import { Arquivo, Registro, Visibilidade } from '../../../shared/models/feed.models';
import { FeedService } from '../../../shared/services/feed.service';
import { AuthService } from '../../../core/auth/auth.service';
import { CriancaStateService } from '../crianca-state.service';
import { PostCardComponent } from './post-card/post-card';
import { PostDetailComponent } from './post-detail/post-detail';
import { EmptyStateComponent } from '../../../shared/components/empty-state/empty-state';
import { LoadingSpinnerComponent } from '../../../shared/components/loading-spinner/loading-spinner';
import { AvatarComponent } from '../../../shared/components/avatar/avatar';
import { FileUploadComponent } from '../../../shared/components/file-upload/file-upload';
import { MediaCaptureComponent } from '../../../shared/components/media-capture/media-capture';
import { VoiceRecorderComponent } from '../../../shared/components/voice-recorder/voice-recorder';
import { ToastService } from '../../../shared/services/toast.service';
import { canModerateContent } from '../../../shared/models/crianca.models';

@Component({
  imports: [PrivateMediaDirective, FormsModule, PostCardComponent, PostDetailComponent, EmptyStateComponent, LoadingSpinnerComponent, AvatarComponent, FileUploadComponent, MediaCaptureComponent, VoiceRecorderComponent],
  templateUrl: './feed.html',
  host: { class: 'flex flex-col flex-1 min-h-0 overflow-y-auto' },
})
export class FeedComponent implements AfterViewInit {
  private readonly confirmation = inject(ConfirmationService);
  private feedService = inject(FeedService);
  auth = inject(AuthService);
  private state = inject(CriancaStateService);
  private el = inject(ElementRef);
  private toast = inject(ToastService);

  crianca = this.state.current;
  registros = signal<Registro[]>([]);
  loading = signal(true);
  loadError = signal(false);
  loadingMore = signal(false);
  hasMore = signal(true);
  offset = signal(0);
  readonly limit = 20;

  newContent = signal('');
  newVisibilidade = signal<Visibilidade>('todos');
  posting = signal(false);
  uploading = signal(false);
  capturing = signal(false);
  voicing = signal(false);
  deleting = signal<string | null>(null);
  selectedPost = signal<Registro | null>(null);
  attachments = signal<Arquivo[]>([]);

  private observer?: IntersectionObserver;

  constructor() {
    toObservable(computed(() => this.crianca()?.id)).pipe(
      distinctUntilChanged(),
      filter((id): id is string => !!id),
      takeUntilDestroyed(),
    ).subscribe(() => {
      this.newContent.set('');
      this.attachments.set([]);
      this.newVisibilidade.set('todos');
      this.loadFeed();
    });
  }

  ngAfterViewInit() {
    const sentinel = this.el.nativeElement.querySelector('#scroll-sentinel');
    if (!sentinel) return;
    this.observer = new IntersectionObserver(entries => {
      if (entries[0].isIntersecting && this.hasMore() && !this.loadingMore()) {
        this.loadMore();
      }
    }, { threshold: 0.1 });
    this.observer.observe(sentinel);
  }

  loadFeed() {
    const id = this.crianca()?.id;
    if (!id) return;
    this.registros.set([]);
    this.offset.set(0);
    this.hasMore.set(true);
    this.loading.set(true);
    this.loadError.set(false);
    this.selectedPost.set(null);
    this.feedService.list(id, this.limit, 0).subscribe({
      next: items => {
        this.registros.set(items);
        this.offset.set(items.length);
        this.hasMore.set(items.length === this.limit);
        this.loading.set(false);
      },
      error: () => {
        this.loadError.set(true);
        this.loading.set(false);
      },
    });
  }

  loadMore() {
    const id = this.crianca()?.id;
    if (!id || !this.hasMore() || this.loadingMore()) return;
    this.loadingMore.set(true);
    this.feedService.list(id, this.limit, this.offset()).subscribe({
      next: items => {
        this.registros.update(prev => [...prev, ...items]);
        this.offset.update(o => o + items.length);
        this.hasMore.set(items.length === this.limit);
        this.loadingMore.set(false);
      },
      error: () => this.loadingMore.set(false),
    });
  }

  onAttachmentUploaded(arquivo: Arquivo) {
    this.attachments.update(list => [...list, arquivo]);
  }

  removeAttachment(id: string) {
    this.attachments.update(list => list.filter(a => a.id !== id));
  }

  updateCommentCount(registroId: string, change: number) {
    this.registros.update(list =>
      list.map(r => r.id === registroId ? { ...r, totalComentarios: Math.max(0, r.totalComentarios + change) } : r)
    );
  }

  canDeleteRegistro(registro: Registro) {
    return canModerateContent(this.crianca(), registro.autorId, this.auth.currentUser()?.id);
  }

  async deleteRegistro(registro: Registro) {
    const id = this.crianca()?.id;
    if (!id || this.deleting() || !this.canDeleteRegistro(registro)) return;
    if (!(await this.confirmation.ask('Excluir este registro?'))) return;
    this.deleting.set(registro.id);
    this.feedService.delete(id, registro.id).subscribe({
      next: () => {
        this.deleting.set(null);
        if (this.crianca()?.id === id) this.loadFeed();
      },
      error: () => {
        this.deleting.set(null);
        this.toast.error('Não foi possível excluir o registro.');
      },
    });
  }

  post() {
    const id = this.crianca()?.id;
    const text = this.newContent().trim();
    if (!id || this.posting() || this.uploading() || this.capturing() || this.voicing()
      || (!text && !this.attachments().length)) return;
    this.posting.set(true);
    this.feedService.create(id, {
      conteudo: text,
      visibilidade: this.newVisibilidade(),
      arquivoIds: this.attachments().map(a => a.id),
    }).subscribe({
      next: (r) => {
        this.registros.update(prev => [r, ...prev]);
        this.newContent.set('');
        this.attachments.set([]);
        this.posting.set(false);
      },
      error: (err) => {
        this.toast.error(err.error?.message ?? 'Erro ao publicar. Tente novamente.');
        this.posting.set(false);
      },
    });
  }
}
