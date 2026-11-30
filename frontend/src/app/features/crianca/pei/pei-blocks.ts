import { Component, input, output } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { PeiBlocks, PeiTable } from './pei-document';

@Component({
  selector: 'app-pei-blocks',
  imports: [FormsModule],
  templateUrl: './pei-blocks.html',
})
export class PeiBlocksComponent {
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

  removeText(index: number) {
    const texts = this.content().texts;
    if (!texts || (texts[index]?.trim() && !confirm('Remover este bloco de texto?'))) return;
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

  removeColumn(table: PeiTable, index: number) {
    if (table.rows.some(row => row[index].trim()) && !confirm('Remover a coluna e seus dados?')) return;
    table.columns.splice(index, 1);
    table.rows.forEach(row => row.splice(index, 1));
    this.changed.emit();
  }
}
