import { Injectable, signal } from '@angular/core';

@Injectable({ providedIn: 'root' })
export class ConfirmationService {
  private readonly pending = signal<string | null>(null);
  readonly message = this.pending.asReadonly();
  private resolve?: (accepted: boolean) => void;

  ask(message: string): Promise<boolean> {
    if (this.resolve) return Promise.resolve(false);
    return new Promise(resolve => {
      this.resolve = resolve;
      this.pending.set(message);
    });
  }

  answer(accepted: boolean) {
    const resolve = this.resolve;
    this.resolve = undefined;
    this.pending.set(null);
    resolve?.(accepted);
  }
}
