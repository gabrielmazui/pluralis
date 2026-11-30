import { TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { UploadService } from '../../services/upload.service';
import { VoiceRecorderComponent } from './voice-recorder';

class TestRecorder {
  static isTypeSupported() { return true; }
  mimeType = 'audio/webm;codecs=opus';
  state: RecordingState = 'inactive';
  ondataavailable?: (event: { data: Blob }) => void;
  onstop?: () => void;
  start() { this.state = 'recording'; }
  stop() {
    this.state = 'inactive';
    this.ondataavailable?.({ data: new Blob(['fake audio'], { type: 'audio/webm' }) });
    this.onstop?.();
  }
}

describe('Voice recorder', () => {
  afterEach(() => { TestBed.resetTestingModule(); vi.restoreAllMocks(); vi.unstubAllGlobals(); });

  function setup() {
    const stop = vi.fn();
    const upload = vi.fn();
    vi.stubGlobal('MediaRecorder', TestRecorder);
    const createObjectURL = vi.spyOn(URL, 'createObjectURL').mockReturnValue('blob:voice-preview');
    const revokeObjectURL = vi.spyOn(URL, 'revokeObjectURL').mockImplementation(() => {});
    const media = { getUserMedia: vi.fn().mockResolvedValue({ getTracks: () => [{ stop }] }) };
    vi.stubGlobal('navigator', { mediaDevices: media });
    TestBed.configureTestingModule({
      imports: [VoiceRecorderComponent],
      providers: [{ provide: UploadService, useValue: { upload } }],
    });
    const fixture = TestBed.createComponent(VoiceRecorderComponent);
    fixture.componentRef.setInput('scope', 'first-chat');
    fixture.detectChanges();
    return { fixture, component: fixture.componentInstance, media, stop, upload, createObjectURL, revokeObjectURL };
  }

  it('keeps a failed upload in preview and uses the same audio on explicit retry', async () => {
    const { component, upload, stop, revokeObjectURL } = setup();
    const attachment = { id: 'voice' };
    upload.mockReturnValueOnce(throwError(() => new Error('offline'))).mockReturnValueOnce(of(attachment));
    const published = vi.fn();
    component.uploaded.subscribe(published);

    await component.start();
    expect(component.phase()).toBe('recording');
    component.stop();
    expect(stop).toHaveBeenCalledOnce();
    expect(component.previewUrl()).toBe('blob:voice-preview');
    expect(upload).not.toHaveBeenCalled();
    component.attach();
    expect(component.phase()).toBe('preview');
    expect(published).not.toHaveBeenCalled();
    component.attach();
    expect(upload.mock.calls[1][0]).toBe(upload.mock.calls[0][0]);
    expect(published).toHaveBeenCalledWith(attachment);
    expect(revokeObjectURL).toHaveBeenCalledWith('blob:voice-preview');
  });

  it('discards the audio when switching children while the permission prompt is open', async () => {
    const { fixture, component, media, stop, upload } = setup();
    let allowMic!: (stream: unknown) => void;
    media.getUserMedia.mockImplementation(() => new Promise(resolve => { allowMic = resolve; }));
    const start = component.start();
    fixture.componentRef.setInput('scope', 'second-chat');
    fixture.detectChanges();
    allowMic({ getTracks: () => [{ stop }] });
    await start;
    expect(stop).toHaveBeenCalledOnce();
    expect(component.phase()).toBe('idle');
    expect(upload).not.toHaveBeenCalled();
  });
});
