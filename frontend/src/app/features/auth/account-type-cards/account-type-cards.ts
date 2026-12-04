import { Component, input, output } from '@angular/core';
import { Usuario } from '../../../shared/models/auth.models';

type AccountType = Usuario['tipoUsuario'];

@Component({
  selector: 'app-account-type-cards',
  template: `
    <div class="grid grid-cols-2 gap-3">
      @for (tipo of tipos(); track tipo) {
        <button type="button"
          class="flex min-w-0 min-h-28 flex-col items-center justify-center rounded-xl border-2 p-3 text-center transition-colors enabled:cursor-pointer enabled:hover:border-primary disabled:opacity-60 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary"
          [class.account-choice]="selected() === null"
          [class.account-choice-professional]="tipo === 'profissional'"
          [class.aspect-square]="selected() === null"
          [class.border-primary]="selected() === tipo"
          [class.bg-primary]="selected() === tipo"
          [class.text-primary-content]="selected() === tipo"
          [class.border-base-300]="selected() !== tipo"
          [attr.aria-pressed]="selected() === null ? null : selected() === tipo"
          [disabled]="disabled()"
          (click)="choose.emit(tipo)">
          <span class="account-icon mb-1 text-2xl" aria-hidden="true">{{ cards[tipo].icon }}</span>
          <span class="text-sm font-bold">{{ cards[tipo].label }}</span>
          <span class="account-description text-xs opacity-70">{{ cards[tipo].description }}</span>
        </button>
      }
    </div>
  `,
  styles: `
    .account-choice {
      --account-tint: var(--color-primary);
      gap: 0.25rem;
      padding-inline: 0.5rem;
      border-radius: 1.1rem;
      background: linear-gradient(155deg, var(--color-base-100), color-mix(in oklch, var(--account-tint) 9%, var(--color-base-100)));
      box-shadow: 0 4px 12px color-mix(in oklch, var(--color-primary) 8%, transparent);
      transition: border-color 180ms ease, box-shadow 220ms ease, transform 220ms ease;
    }

    .account-choice-professional {
      --account-tint: var(--color-accent);
    }

    .account-choice .account-icon {
      display: grid;
      place-items: center;
      width: 3rem;
      aspect-ratio: 1;
      border-radius: 1rem;
      background: color-mix(in oklch, var(--account-tint) 16%, var(--color-base-100));
      transition: transform 220ms ease;
    }

    .account-choice .account-description {
      max-width: 11em;
      line-height: 1.35;
    }

    .account-choice:enabled:is(:hover, :focus-visible) {
      border-color: var(--color-primary);
      box-shadow: 0 10px 22px color-mix(in oklch, var(--color-primary) 18%, transparent);
      transform: translateY(-4px);
    }

    .account-choice:enabled:is(:hover, :focus-visible) .account-icon {
      transform: scale(1.08);
    }

    .account-choice:enabled:active {
      transform: translateY(0) scale(0.98);
    }

    @media (prefers-reduced-motion: reduce) {
      .account-choice, .account-choice .account-icon {
        transition: none;
        transform: none !important;
      }
    }
  `,
})
export class AccountTypeCardsComponent {
  readonly tipos = input<readonly AccountType[]>(['responsavel', 'profissional']);
  readonly selected = input<AccountType | null>(null);
  readonly disabled = input(false);
  readonly choose = output<AccountType>();

  protected readonly cards = {
    responsavel: { icon: '👨‍👩‍👧', label: 'Responsável', description: 'Pai, mãe ou responsável' },
    profissional: { icon: '🩺', label: 'Profissional', description: 'Terapeuta, professor, etc.' },
  };
}
