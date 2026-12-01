import { ConfirmationService } from '../../../shared/services/confirmation.service';
import { inject, Component, input, output } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { PeiBlocks, PeiTable } from './pei-document';

@Component({
  selector: 'app-pei-blocks',
  imports: [FormsModule],
  templateUrl: './pei-blocks.html',
  styles: `
    .field { display: block; font-size: 13px; font-weight: 700; margin-bottom: 20px; }
    .field textarea {
      display: block; width: 100%; resize: vertical; min-height: 70px; margin-top: 7px;
      border: 1px solid var(--color-base-300); border-radius: 9px; padding: 12px;
      line-height: 1.6; font-weight: 400; background: var(--color-base-100);
    }
    .field textarea:focus { outline: 2px solid var(--color-primary); outline-offset: 2px; }
  `,
})
export class PeiBlocksComponent {
  private readonly confirmation = inject(ConfirmationService);
  content = input.required<PeiBlocks>();
  allowText = input(true);
  changed = output<void>();
  readonly blankCell = () => '';
  tableTitle = '';
  columnCount = 2;
  rowCount = 2;

  addText() {
    (this.content().texts ??= []).push('');
    this.changed.emit();
  }

  async removeText(index: number) {
    const texts = this.content().texts;
    if (!texts || (texts[index]?.trim() && !(await this.confirmation.ask('Remover este bloco de texto?')))) return;
    texts.splice(index, 1);
    this.changed.emit();
  }

  openTableDialog(dialog: HTMLDialogElement) {
    this.tableTitle = '';
    this.columnCount = 2;
    this.rowCount = 2;
    dialog.showModal();
  }

  addTable(dialog: HTMLDialogElement) {
    const content = this.content();
    if ((content.tables?.length ?? 0) >= 10) return;
    (content.tables ??= []).push({
      title: this.tableTitle.trim(),
      columns: Array.from({ length: this.columnCount }, (_, index) => 'Coluna ' + (index + 1)),
      rows: Array.from({ length: this.rowCount }, () => Array.from({ length: this.columnCount }, this.blankCell)),
    });
    this.changed.emit();
    dialog.close();
  }

  addCheck() {
    const content = this.content();
    (content.checks ??= []).push({ label: '', checked: false });
    this.changed.emit();
  }

  addColumn(table: PeiTable) {
    table.columns.push('Coluna ' + (table.columns.length + 1));
    table.rows.forEach(row => row.push(''));
    this.changed.emit();
  }

  async removeColumn(table: PeiTable, index: number) {
    if (table.rows.some(row => row[index].trim()) && !(await this.confirmation.ask('Remover a coluna e seus dados?'))) return;
    table.columns.splice(index, 1);
    table.rows.forEach(row => row.splice(index, 1));
    this.changed.emit();
  }
}
