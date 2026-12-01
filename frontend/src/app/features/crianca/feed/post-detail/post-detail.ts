import { ConfirmationService } from '../../../../shared/services/confirmation.service';
import { PrivateMediaDirective } from '../../../../shared/components/private-media.directive';
import { Component, input, output, signal, inject, computed, OnInit } from '@angular/core';
import { Comentario, Registro } from '../../../../shared/models/feed.models';
import { Crianca, canModerateContent } from '../../../../shared/models/crianca.models';
import { FeedService } from '../../../../shared/services/feed.service';
import { AuthService } from '../../../../core/auth/auth.service';
import { AvatarComponent } from '../../../../shared/components/avatar/avatar';
import { RelativeTimePipe } from '../../../../shared/components/relative-time.pipe';
import { FormsModule } from '@angular/forms';
import { MediaPlayerComponent } from '../../../../shared/components/media-player/media-player';
import { MediaGalleryComponent } from '../../../../shared/components/media-gallery/media-gallery';
import { ToastService } from '../../../../shared/services/toast.service';

@Component({
  selector: 'app-post-detail',
  imports: [PrivateMediaDirective, AvatarComponent, RelativeTimePipe, FormsModule, MediaPlayerComponent, MediaGalleryComponent],
  templateUrl: './post-detail.html',
})
export class PostDetailComponent implements OnInit {
  private readonly confirmation = inject(ConfirmationService);
  registro = input.required<Registro>();
  crianca = input.required<Crianca>();
  close = output<void>();
  commentCountChanged = output<number>();

  private feedService = inject(FeedService);
  private toast = inject(ToastService);
  auth = inject(AuthService);

  comments = signal<Comentario[]>([]);
  loading = signal(true);
  newComment = signal('');
  sending = signal(false);
  deletingComment = signal<string | null>(null);
  images = computed(() => (this.registro().anexos ?? []).filter(a => a.tipo === 'imagem'));

  ngOnInit() {
    this.feedService.getComentarios(this.crianca().id, this.registro().id).subscribe({
      next: list => { this.comments.set(list); this.loading.set(false); },
      error: () => this.loading.set(false),
    });
  }

  submitComment() {
    const text = this.newComment().trim();
    if (!text || this.sending()) return;
    this.sending.set(true);
    this.feedService.addComentario(this.crianca().id, this.registro().id, { conteudo: text }).subscribe({
      next: (c) => {
        this.comments.update(list => [...list, c]);
        this.newComment.set('');
        this.sending.set(false);
        this.commentCountChanged.emit(1);
      },
      error: () => this.sending.set(false),
    });
  }

  canDeleteComment(comment: Comentario) {
    return canModerateContent(this.crianca(), comment.autorId, this.auth.currentUser()?.id);
  }

  async deleteComment(comment: Comentario) {
    if (this.deletingComment() || !this.canDeleteComment(comment)) return;
    if (!(await this.confirmation.ask('Excluir este comentário?'))) return;
    this.deletingComment.set(comment.id);
    this.feedService.deleteComentario(this.crianca().id, this.registro().id, comment.id).subscribe({
      next: () => {
        this.comments.update(list => list.filter(item => item.id !== comment.id));
        this.deletingComment.set(null);
        this.commentCountChanged.emit(-1);
      },
      error: () => {
        this.deletingComment.set(null);
        this.toast.error('Não foi possível excluir o comentário.');
      },
    });
  }
}
