import { Component, input, output, signal } from '@angular/core';
import type { ExportFormat } from '../document-export';

@Component({
  selector: 'app-document-export-button',
  template: `
    <div class="relative" (focusout)="closeOutside($event)" (keydown.escape)="open.set(false)">
      <button type="button" [class]="buttonClass()" [disabled]="disabled()" [attr.aria-expanded]="open()" (click)="open.set(!open())">
        Exportar
        <svg class="w-4 h-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" aria-hidden="true"><path d="m6 9 6 6 6-6"/></svg>
      </button>
      @if (open()) {
        <div class="absolute z-20 right-0 mt-1 w-40 rounded-xl border border-base-300 bg-base-100 shadow-lg p-1">
          <button type="button" class="btn btn-sm btn-ghost w-full justify-start" (click)="choose('pdf')">PDF</button>
          <button type="button" class="btn btn-sm btn-ghost w-full justify-start" (click)="choose('docx')">Word (.docx)</button>
        </div>
      }
    </div>
  `,
})
export class DocumentExportButtonComponent {
  readonly disabled = input(false);
  readonly buttonClass = input('btn btn-sm btn-outline btn-primary');
  readonly formatSelected = output<ExportFormat>();
  readonly open = signal(false);

  closeOutside(event: FocusEvent) {
    if (!(event.currentTarget as HTMLElement).contains(event.relatedTarget as Node | null)) this.open.set(false);
  }

  choose(format: ExportFormat) {
    this.open.set(false);
    this.formatSelected.emit(format);
  }
}
