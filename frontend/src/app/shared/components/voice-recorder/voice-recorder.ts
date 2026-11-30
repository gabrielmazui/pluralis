import { Component, effect, inject, input, OnDestroy, output, signal, untracked } from '@angular/core';
import { Subscription } from 'rxjs';
import { Arquivo } from '../../models/feed.models';
import { UploadService } from '../../services/upload.service';

type VoicePhase = 'idle' | 'permission' | 'recording' | 'stopping' | 'preview' | 'uploading';

@Component({
  selector: 'app-voice-recorder',
  templateUrl: './voice-recorder.html',
  host: { '[class.grow]': "phase() !== 'idle'" },
})
export class VoiceRecorderComponent implements OnDestroy {
  private readonly service = inject(UploadService);
  readonly scope = input.required<string>();
  readonly disabled = input(false);
  readonly quickSend = input(false);
  readonly busy = output<boolean>();
  readonly uploaded = output<Arquivo>();

  readonly phase = signal<VoicePhase>('idle');
  readonly elapsed = signal(0);
  readonly previewUrl = signal<string | null>(null);
  readonly error = signal('');
  private stream?: MediaStream;
  private recorder?: MediaRecorder;
  private file?: File;
  private ticker?: ReturnType<typeof setInterval>;
  private upload?: Subscription;
  private generation = 0;

  constructor() {
    effect(() => {
      this.scope();
      untracked(() => this.reset());
    });
  }

  async start() {
    if (this.disabled() || this.phase() !== 'idle') return;
    if (typeof MediaRecorder === 'undefined' || !navigator.mediaDevices?.getUserMedia) {
      this.error.set('O microfone precisa de HTTPS ou localhost e de um navegador compatível.');
      return;
    }
    const generation = ++this.generation;
    this.error.set('');
    this.phase.set('permission');
    this.busy.emit(true);
    try {
      const stream = await navigator.mediaDevices.getUserMedia({
        audio: { echoCancellation: true, noiseSuppression: true, channelCount: 1 },
      });
      if (generation !== this.generation) {
        stream.getTracks().forEach(track => track.stop());
        return;
      }
      this.stream = stream;
      const format = ['audio/webm;codecs=opus', 'audio/ogg;codecs=opus', 'audio/mp4']
        .find(type => MediaRecorder.isTypeSupported(type));
      const recorder = new MediaRecorder(stream, format ? { mimeType: format } : undefined);
      this.recorder = recorder;
      const chunks: Blob[] = [];
      recorder.ondataavailable = event => { if (event.data.size) chunks.push(event.data); };
      recorder.onstop = () => {
        if (generation === this.generation) this.makePreview(chunks, recorder.mimeType);
      };
      recorder.onerror = () => {
        if (generation !== this.generation) return;
        this.reset();
        this.error.set('Não foi possível gravar. Confira o microfone e tente de novo.');
      };
      recorder.start(250);
      const started = performance.now();
      this.phase.set('recording');
      this.ticker = setInterval(() => {
        this.elapsed.set(Math.min(120, Math.floor((performance.now() - started) / 1000)));
        if (this.elapsed() >= 120) this.stop();
      }, 200);
    } catch {
      if (generation !== this.generation) return;
      this.reset();
      this.error.set('Não foi possível abrir o microfone. Confira a permissão no navegador.');
    }
  }

  stop() {
    if (this.recorder?.state !== 'recording') return;
    this.phase.set('stopping');
    clearInterval(this.ticker);
    this.recorder.stop();
  }

  private makePreview(chunks: Blob[], type: string) {
    this.releaseMic();
    if (!chunks.length) {
      this.reset();
      this.error.set('Nenhum áudio foi gravado.');
      return;
    }
    const mime = (type || chunks[0].type).split(';')[0];
    if (!mime?.startsWith('audio/')) {
      this.reset();
      this.error.set('O navegador não produziu um formato de áudio compatível.');
      return;
    }
    const extension = mime.endsWith('mp4') ? 'm4a' : mime.endsWith('ogg') ? 'ogg' : 'webm';
    this.file = new File(chunks, `audio_${Date.now()}.${extension}`, { type: mime });
    if (this.file.size > 50 * 1024 * 1024) {
      this.reset();
      this.error.set('O áudio ultrapassou 50 MB.');
      return;
    }
    this.previewUrl.set(URL.createObjectURL(this.file));
    this.phase.set('preview');
  }

  attach() {
    if (!this.file || this.phase() !== 'preview') return;
    this.error.set('');
    this.phase.set('uploading');
    const scope = this.scope();
    this.upload = this.service.upload(this.file).subscribe({
      next: file => {
        this.reset();
        if (this.scope() === scope) this.uploaded.emit(file);
      },
      error: () => {
        this.phase.set('preview');
        this.error.set('Não foi possível enviar o áudio. Sua gravação foi mantida.');
      },
    });
  }

  formatTime() {
    const seconds = this.elapsed();
    return `${Math.floor(seconds / 60)}:${String(seconds % 60).padStart(2, '0')}`;
  }

  reset() {
    this.generation++;
    this.upload?.unsubscribe();
    this.upload = undefined;
    this.releaseMic();
    const preview = this.previewUrl();
    if (preview) URL.revokeObjectURL(preview);
    this.previewUrl.set(null);
    this.file = undefined;
    this.elapsed.set(0);
    this.error.set('');
    if (this.phase() !== 'idle') {
      this.phase.set('idle');
      this.busy.emit(false);
    }
  }

  private releaseMic() {
    clearInterval(this.ticker);
    this.ticker = undefined;
    const recorder = this.recorder;
    this.recorder = undefined;
    if (recorder) {
      recorder.ondataavailable = recorder.onstop = recorder.onerror = null;
      if (recorder.state !== 'inactive') recorder.stop();
    }
    this.stream?.getTracks().forEach(track => track.stop());
    this.stream = undefined;
  }

  ngOnDestroy() { this.reset(); }
}
