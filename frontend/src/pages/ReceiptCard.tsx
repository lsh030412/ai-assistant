import { useEffect, useState } from 'react';
import { getReceipt, originalUrl, updateReceipt, type Receipt, type ReceiptUpdate } from '../api/client';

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

type Props = {
  receiptId: number;
  documentId: number;
  /** 승인함에서 쓸 때: 저장 대신 승인(경비 등록)한다. changed는 값을 고쳤는지. */
  onRegister?: (update: ReceiptUpdate, changed: boolean) => Promise<void>;
};

/** 영수증: 원본 이미지, 읽어 낸 필드(고칠 수 있다), 검증 경고. 경비 등록은 승인함에서 한다. */
export default function ReceiptCard({ receiptId, documentId, onRegister }: Props) {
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

  const changed = JSON.stringify(form) !== JSON.stringify(toForm(receipt));
  const current = (): ReceiptUpdate => ({
    vendor: form.vendor.trim() || undefined,
    date: form.date || undefined,
    total: num(form.total),
    items: form.items.map((item) => ({ name: item.name, quantity: num(item.quantity), price: num(item.price) })),
  });

  const save = async () => {
    if (onRegister) {
      setSaving(true);
      await onRegister(current(), changed);
      setSaving(false);
      return;
    }
    setSaving(true);
    setError(null);
    setMessage(null);
    try {
      const saved = await updateReceipt(receiptId, current());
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
    <section aria-label="영수증" className="receipt plain">
      <h2>영수증</h2>
      <a href={originalUrl(documentId)} target="_blank" rel="noreferrer" className="receipt-photo">
        <img src={originalUrl(documentId)} alt="영수증 원본" />
      </a>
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
          <legend>품목</legend>
          <div className="receipt-item receipt-head" aria-hidden="true">
            <span>이름</span>
            <span>수량</span>
            <span>단가</span>
          </div>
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
        {(receipt.warnings ?? []).length === 0 && !changed && (
          <p>
            <span className="chip chip-green">품목 합과 합계가 같아요</span>
          </p>
        )}
        {(receipt.warnings ?? []).length > 0 && (
          <ul className="warnings" aria-label="영수증 경고">
            {(receipt.warnings ?? []).map((warning, index) => (
              <li key={index}>{warning.reason}</li>
            ))}
          </ul>
        )}
        {editable && (
          <button type="submit" className="receipt-submit" disabled={saving}>
            {!onRegister ? '저장' : changed ? '고친 값으로 경비 등록' : '경비로 등록'}
          </button>
        )}
        {message && <p role="status">{message}</p>}
        {error && <p role="alert">{error}</p>}
      </form>
    </section>
  );
}
