import catalog from '../../../shared/models/pei-pdf-template.json';
export interface PeiTable { title: string; columns: string[]; rows: string[][]; }
export interface PeiCheck { label: string; checked: boolean; }
export interface PeiBlocks { tables?: PeiTable[]; checks?: PeiCheck[]; texts?: string[]; }
export interface Subtopic extends PeiBlocks { key: string; title: string; text: string; hideText?: boolean; }
export interface Topic extends PeiBlocks {
  key: string; title: string; enabled: boolean; fields: Record<string, string>; selected: string[];
  subtopics?: Subtopic[];
  hiddenFields?: string[];
}
export interface PeiDocument { version: number; topics: Topic[]; }
export interface PeiVersion { id: string; ano: number; semestre: number; criadoEm: string; expiraEm: string; }
export const PEI_CATALOG = catalog;
export function emptyTopics(): Topic[] {
  return catalog.map(t => ({ key: t.key, title: t.title, enabled: true, fields: {}, selected: [] }));
}
