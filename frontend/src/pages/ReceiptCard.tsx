import { useEffect, useState } from 'react';
import { getReceipt, originalUrl, updateReceipt, type Receipt } from '../api/client';

type ItemForm = { name: string; quantity: string; price: string };
type Form = { vendor: string; date: string; total: string; items: ItemForm[] };

function toForm(receipt: Receipt): Form {
  return {
    vendor: receipt.vendor ?? '',
    date: receipt.date ?? '',
    total: receipt.total?.toString() ?? '',
    items: (receipt.items ?? []).map((item) => ({
      name: item.name ?? '',
      quantity: item.quantity?.toString() ?? '',
      price: item.price?.toString() ?? '',
    })),
  };
}

const num = (text: string) => (text.trim() === '' ? undefined : Number(text));

/** 영수증: 원본 이미지, 읽어 낸 필드(고칠 수 있다), 검증 경고. 경비 등록은 승인함(단계 4)에서 한다. */
export default function ReceiptCard({ receiptId, documentId }: { receiptId: number; documentId: number }) {
  const [receipt, setReceipt] = useState<Receipt | null>(null);
  const [form, setForm] = useState<Form | null>(null);
  const [message, setMessage] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);

  useEffect(() => {
    let ignore = false;
    getReceipt(receiptId).then(
      (loaded) => {
        if (ignore) return;
        setReceipt(loaded);
        setForm(toForm(loaded));
      },
      (failure: unknown) => {
        if (!ignore) setError(`영수증을 불러오지 못했습니다: ${failure instanceof Error ? failure.message : String(failure)}`);
      },
    );
    return () => {
      ignore = true;
    };
  }, [receiptId]);

  if (!receipt || !form) {
    return error ? <p role="alert">{error}</p> : <p role="status">영수증을 불러오는 중…</p>;
  }

  const warned = new Set((receipt.warnings ?? []).map((warning) => warning.field));
  const editable = receipt.status === 'PENDING';

  const change = (next: Partial<Form>) => {
    setForm({ ...form, ...next });
    setMessage(null);
  };
  const changeItem = (index: number, next: Partial<ItemForm>) =>
    change({ items: form.items.map((item, i) => (i === index ? { ...item, ...next } : item)) });

  const save = async () => {
    setSaving(true);
    setError(null);
    setMessage(null);
    try {
      const saved = await updateReceipt(receiptId, {
        vendor: form.vendor.trim() || undefined,
        date: form.date || undefined,
        total: num(form.total),
        items: form.items.map((item) => ({
          name: item.name,
          quantity: num(item.quantity),
          price: num(item.price),
        })),
      });
      setReceipt(saved);
      setForm(toForm(saved));
      setMessage('저장했습니다.');
    } catch (failure) {
      setError(`저장하지 못했습니다: ${failure instanceof Error ? failure.message : String(failure)}`);
    }
    setSaving(false);
  };

  const field = (key: 'vendor' | 'date' | 'total', label: string, type: string) => (
    <label className={warned.has(key) ? 'warned' : undefined}>
      {label}
      <input
        type={type}
        min={type === 'number' ? 0 : undefined}
        value={form[key]}
        disabled={!editable}
        aria-invalid={warned.has(key)}
        onChange={(event) => change({ [key]: event.target.value })}
      />
    </label>
  );

  return (
    <section aria-label="영수증" className="receipt">
      <h2>영수증</h2>
      <img src={originalUrl(documentId)} alt="영수증 원본" />
      <form
        onSubmit={(event) => {
          event.preventDefault();
          void save();
        }}
      >
        {field('vendor', '상호', 'text')}
        {field('date', '날짜', 'date')}
        {field('total', '합계(원)', 'number')}
        <fieldset className={warned.has('items') ? 'warned' : undefined}>
          <legend>품목 (이름 · 수량 · 단가)</legend>
          {form.items.map((item, index) => (
            <div key={index} className="receipt-item">
              <input
                aria-label={`품목 ${index + 1} 이름`}
                value={item.name}
                required
                disabled={!editable}
                onChange={(event) => changeItem(index, { name: event.target.value })}
              />
              <input
                aria-label={`품목 ${index + 1} 수량`}
                type="number"
                min={0}
                value={item.quantity}
                disabled={!editable}
                onChange={(event) => changeItem(index, { quantity: event.target.value })}
              />
              <input
                aria-label={`품목 ${index + 1} 단가`}
                type="number"
                min={0}
                value={item.price}
                disabled={!editable}
                onChange={(event) => changeItem(index, { price: event.target.value })}
              />
              {editable && (
                <button type="button" onClick={() => change({ items: form.items.filter((_, i) => i !== index) })}>
                  빼기
                </button>
              )}
            </div>
          ))}
          {editable && (
            <button type="button" onClick={() => change({ items: [...form.items, { name: '', quantity: '', price: '' }] })}>
              품목 추가
            </button>
          )}
        </fieldset>
        {(receipt.warnings ?? []).length > 0 && (
          <ul className="warnings" aria-label="영수증 경고">
            {(receipt.warnings ?? []).map((warning, index) => (
              <li key={index}>{warning.reason}</li>
            ))}
          </ul>
        )}
        {editable && (
          <button type="submit" disabled={saving}>
            저장
          </button>
        )}
        {message && <p role="status">{message}</p>}
        {error && <p role="alert">{error}</p>}
      </form>
    </section>
  );
}
