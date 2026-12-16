export function escapeHtml(str) {
  if (str === null || str === undefined) return '';
  return String(str)
    .replaceAll('&', '&amp;')
    .replaceAll('<', '&lt;')
    .replaceAll('>', '&gt;')
    .replaceAll('"', '&quot;')
    .replaceAll("'", '&#39;');
}

export function formatMoney(value) {
  const num = Number(value || 0);
  return new Intl.NumberFormat('ru-RU', {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2
  }).format(num) + ' ₽';
}

export function formatBytes(bytes) {
  const b = Number(bytes || 0);
  if (b < 1024) return `${b} Б`;
  if (b < 1024 * 1024) return `${(b / 1024).toFixed(1)} КБ`;
  return `${(b / (1024 * 1024)).toFixed(2)} МБ`;
}

export function formatDate(isoOrDate) {
  if (!isoOrDate) return '—';
  const raw = String(isoOrDate);
  if (raw.includes('T')) {
    const d = new Date(raw);
    if (!Number.isNaN(d.getTime())) {
      const y = d.getFullYear();
      const m = String(d.getMonth() + 1).padStart(2, '0');
      const day = String(d.getDate()).padStart(2, '0');
      return `${y}-${m}-${day}`;
    }
  }
  return raw.slice(0, 10);
}

export function formatDateTime(isoOrDate) {
  if (!isoOrDate) return '—';
  const d = new Date(isoOrDate);
  if (Number.isNaN(d.getTime())) return String(isoOrDate);
  const y = d.getFullYear();
  const m = String(d.getMonth() + 1).padStart(2, '0');
  const day = String(d.getDate()).padStart(2, '0');
  const hh = String(d.getHours()).padStart(2, '0');
  const mm = String(d.getMinutes()).padStart(2, '0');
  const ss = String(d.getSeconds()).padStart(2, '0');
  return `${y}-${m}-${day} ${hh}:${mm}:${ss}`;
}

export function todayIso() {
  const d = new Date();
  const y = d.getFullYear();
  const m = String(d.getMonth() + 1).padStart(2, '0');
  const day = String(d.getDate()).padStart(2, '0');
  return `${y}-${m}-${day}`;
}

export function addDaysIso(days) {
  const d = new Date();
  d.setDate(d.getDate() + days);
  const y = d.getFullYear();
  const m = String(d.getMonth() + 1).padStart(2, '0');
  const day = String(d.getDate()).padStart(2, '0');
  return `${y}-${m}-${day}`;
}

export function addMonthsToIsoDate(isoDate, months) {
  const base = isoDate ? new Date(`${isoDate}T00:00:00`) : new Date();
  if (Number.isNaN(base.getTime())) return addDaysIso(months * 30);
  base.setMonth(base.getMonth() + months);
  const y = base.getFullYear();
  const m = String(base.getMonth() + 1).padStart(2, '0');
  const day = String(base.getDate()).padStart(2, '0');
  return `${y}-${m}-${day}`;
}

export function currentMonthIso() {
  const d = new Date();
  const y = d.getFullYear();
  const m = String(d.getMonth() + 1).padStart(2, '0');
  return `${y}-${m}`;
}

export function statusLabel(code) {
  const map = {
    ACTIVE: { text: 'Действует', cls: 'status-ok' },
    ARCHIVED: { text: 'В архиве', cls: 'status-muted' },
    FREE: { text: 'Свободно', cls: 'status-ok' },
    OCCUPIED: { text: 'Занято', cls: 'status-warn' },
    MAINTENANCE: { text: 'На ремонте', cls: 'status-danger' },
    DRAFT: { text: 'Черновик', cls: 'status-muted' },
    EXPIRED: { text: 'Истёк', cls: 'status-warn' },
    TERMINATED: { text: 'Расторгнут', cls: 'status-danger' },
    PAID: { text: 'Оплачен', cls: 'status-ok' },
    PARTIAL: { text: 'Частично оплачен', cls: 'status-warn' },
    UNPAID: { text: 'Не оплачен', cls: 'status-warn' },
    OVERDUE: { text: 'Просрочен', cls: 'status-danger' },
    OPEN: { text: 'Открыто', cls: 'status-warn' },
    IN_PROGRESS: { text: 'В работе', cls: 'status-ok' },
    RESOLVED: { text: 'Решено', cls: 'status-ok' },
    CLOSED: { text: 'Закрыто', cls: 'status-muted' },
    LOW: { text: 'Низкий', cls: 'status-muted' },
    MEDIUM: { text: 'Средний', cls: 'status-warn' },
    HIGH: { text: 'Высокий', cls: 'status-danger' },
    URGENT: { text: 'Срочный', cls: 'status-danger' }
  };
  return map[code] || { text: code || '—', cls: 'status-muted' };
}

export function roleTitle(role) {
  switch (role) {
    case 'ADMIN': return 'Администратор';
    case 'STAFF': return 'Сотрудник администрации ТРЦ';
    case 'TENANT': return 'Арендатор';
    default: return role;
  }
}

export function showToast(message, isError = false) {
  const container = document.getElementById('toast-container');
  const el = document.createElement('div');
  el.className = `toast ${isError ? 'toast-error' : ''}`;
  el.textContent = message;
  container.appendChild(el);
  setTimeout(() => {
    el.remove();
  }, 3800);
}

export function openModal(title, htmlContent, options = {}) {
  document.getElementById('modal-title').textContent = title;
  const win = document.getElementById('modal-window');
  if (win) {
    win.classList.toggle('modal-window-wide', Boolean(options.wide));
  }
  const body = document.getElementById('modal-body');
  body.innerHTML = htmlContent;
  document.getElementById('modal-backdrop').classList.remove('hidden');
  return body;
}

export function closeModal() {
  document.getElementById('modal-backdrop').classList.add('hidden');
  const win = document.getElementById('modal-window');
  if (win) {
    win.classList.remove('modal-window-wide');
  }
  document.getElementById('modal-body').innerHTML = '';
}

export function triggerTextDownload(fileName, content, mimeType = 'text/csv;charset=utf-8') {
  const blob = new Blob([content], { type: mimeType });
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = fileName;
  document.body.appendChild(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}