import { Prisma } from '@prisma/client';

const GROUPS: Record<string, string> = {
  a: 'àáạảãâầấậẩẫăằắặẳẵ',
  e: 'èéẹẻẽêềếệểễ',
  i: 'ìíịỉĩ',
  o: 'òóọỏõôồốộổỗơờớợởỡ',
  u: 'ùúụủũưừứựửữ',
  y: 'ỳýỵỷỹ',
  d: 'đ',
};
// Cả chữ hoa lẫn thường -> chữ thường không dấu, nên không phụ thuộc locale của lower() trong Postgres.
const FROM = Object.values(GROUPS).map((v) => v + v.toUpperCase()).join('');
const TO = Object.entries(GROUPS).map(([k, v]) => k.repeat([...v].length * 2)).join('');

export function stripVietnamese(text: string): string {
  return text.normalize('NFC').replace(/[^\x00-\x7f]/g, (c) => {
    const i = [...FROM].indexOf(c);
    return i >= 0 ? TO[i] : c;
  }).toLowerCase();
}

// shortcut: translate() + LIKE quét cả bảng, đủ cho dữ liệu nhỏ; lớn thì thêm cột/chỉ mục unaccent.
export function vnLike(column: string, keyword: string): Prisma.Sql {
  const pattern = `%${stripVietnamese(keyword.trim()).replace(/[\\%_]/g, '\\$&')}%`;
  return Prisma.sql`lower(translate(${Prisma.raw(column)}, ${FROM}, ${TO})) LIKE ${pattern}`;
}
