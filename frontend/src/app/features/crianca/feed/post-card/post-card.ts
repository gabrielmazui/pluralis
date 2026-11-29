import { PrivateMediaDirective } from '../../../../shared/components/private-media.directive';
import { Component, computed, input, output } from '@angular/core';
import { Anexo, Registro } from '../../../../shared/models/feed.models';
import { Crianca } from '../../../../shared/models/crianca.models';
import { AvatarComponent } from '../../../../shared/components/avatar/avatar';
import { RelativeTimePipe } from '../../../../shared/components/relative-time.pipe';
import { MediaPlayerComponent } from '../../../../shared/components/media-player/media-player';
import { MediaGalleryComponent } from '../../../../shared/components/media-gallery/media-gallery';

@Component({
  selector: 'app-post-card',
  imports: [PrivateMediaDirective, AvatarComponent, RelativeTimePipe, MediaPlayerComponent, MediaGalleryComponent],
  templateUrl: './post-card.html',
})
export class PostCardComponent {
  registro = input.required<Registro>();
  crianca = input.required<Crianca>();
  openDetail = output<Registro>();
  canDelete = input(false);
  deleting = input(false);
  deleteRequested = output<void>();

  images = computed(() => (this.registro().anexos ?? []).filter(a => a.tipo === 'imagem'));
  audios = computed(() => (this.registro().anexos ?? []).filter(a => a.tipo === 'audio'));
  videos = computed(() => (this.registro().anexos ?? []).filter(a => a.tipo === 'video'));
  docs = computed(() => (this.registro().anexos ?? []).filter(a => a.tipo === 'documento' || a.tipo === 'outro'));
  hasAttachments = computed(() => (this.registro().anexos?.length ?? 0) > 0);
}
