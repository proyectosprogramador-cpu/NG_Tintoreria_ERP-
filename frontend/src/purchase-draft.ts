type DraftLine = Record<string, unknown>;
type Draft = {lines: DraftLine[]; [key: string]: unknown};
type CreatedItem = {id: string; baseUnit?: string};

// A delayed catalog response must never reopen a closed draft or select an item
// in another row after the original row has changed or moved.
export function selectCreatedItem(
  draft: Draft | null,
  index: number,
  originalLine: DraftLine,
  item: CreatedItem,
  copyUnit = false,
): Draft | null {
  if (!draft || !Array.isArray(draft.lines) || draft.lines[index] !== originalLine) return draft;
  return {
    ...draft,
    lines: draft.lines.map((line, position) => position === index
      ? {...line, inventoryItemId: item.id, ...(copyUnit ? {unit: item.baseUnit || 'KG'} : {})}
      : line),
  };
}
