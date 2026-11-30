import { Component, input, output, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';

@Component({
  selector: 'app-email-code',
  imports: [FormsModule],
  template: `
    <form (ngSubmit)="submit()" class="flex flex-col gap-3">
      <label class="flex flex-col gap-1 text-sm font-semibold">
        Código enviado por e-mail
        <input type="text" inputmode="numeric" autocomplete="one-time-code" maxlength="6"
          name="codigo" class="input input-bordered w-full tracking-widest" [ngModel]="code()"
          (ngModelChange)="code.set($event)" />
      </label>
      <button class="btn btn-primary" [disabled]="busy() || !valid()">Confirmar código</button>
    </form>
  `,
})
export class EmailCodeComponent {
  busy = input(false);
  verified = output<string>();
  code = signal('');

  valid() { return /^[0-9]{6}$/.test(this.code()); }

  submit() {
    if (!this.busy() && this.valid()) this.verified.emit(this.code());
  }
}
