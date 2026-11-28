import { HttpClient } from '@angular/common/http';
import { Directive, effect, inject, input, signal } from '@angular/core';

@Directive({
  selector: '[appMediaSrc], [appMediaHref]',
  host: {
    '[attr.src]': 'appMediaSrc() == null ? null : resolved()',
    '[attr.href]': 'appMediaHref() == null ? null : resolved()',
  },
})
export class PrivateMediaDirective {
  readonly appMediaSrc = input<string | null>();
  readonly appMediaHref = input<string | null>();
  protected readonly resolved = signal<string | null>(null);
  private readonly http = inject(HttpClient);

  constructor() {
    effect(onCleanup => {
      const url = this.appMediaSrc() ?? this.appMediaHref();
      this.resolved.set(null);
      if (!url) return;

      const target = new URL(url, document.baseURI);
      if (target.origin !== location.origin || !target.pathname.startsWith('/api/uploads/')) {
        this.resolved.set(url);
        return;
      }

      let objectUrl: string | undefined;
      const request = this.http.get(target.pathname, { responseType: 'blob' }).subscribe({
        next: blob => {
          objectUrl = URL.createObjectURL(blob);
          this.resolved.set(objectUrl);
        },
        error: () => this.resolved.set(null),
      });
      onCleanup(() => {
        request.unsubscribe();
        if (objectUrl) URL.revokeObjectURL(objectUrl);
      });
    });
  }
}
