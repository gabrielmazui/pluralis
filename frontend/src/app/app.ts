import { Component, effect, ElementRef, inject, viewChild } from '@angular/core';
import { RouterOutlet } from '@angular/router';
import { ConfirmationService } from './shared/services/confirmation.service';

@Component({
  imports: [RouterOutlet],
  selector: 'app-root',
  template: `
    <router-outlet />
    <dialog #confirmationDialog class="modal"
      aria-labelledby="confirmation-title" aria-describedby="confirmation-message"
      (cancel)="cancelConfirmation($event)">
      <div class="modal-box rounded-2xl border border-base-300 bg-base-100 text-base-content shadow-xl">
        <h2 id="confirmation-title" class="text-lg font-bold">Confirmar ação</h2>
        <p id="confirmation-message" class="mt-3 break-words">{{ confirmation.message() }}</p>
        <div class="modal-action">
          <button type="button" class="btn btn-ghost" autofocus (click)="confirmation.answer(false)">Cancelar</button>
          <button type="button" class="btn btn-primary" (click)="confirmation.answer(true)">Confirmar</button>
        </div>
      </div>
    </dialog>
  `,
})
export class App {
  protected readonly confirmation = inject(ConfirmationService);
  private readonly dialog = viewChild<ElementRef<HTMLDialogElement>>('confirmationDialog');

  constructor() {
    effect(() => {
      const message = this.confirmation.message();
      const dialog = this.dialog()?.nativeElement;
      if (!dialog) return;
      if (message !== null && !dialog.open) dialog.showModal();
      if (message === null && dialog.open) dialog.close();
    });
  }

  protected cancelConfirmation(event: Event) {
    event.preventDefault();
    this.confirmation.answer(false);
  }
}
