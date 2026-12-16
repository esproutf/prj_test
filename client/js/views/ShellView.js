import {
  addDaysIso,
  closeModal,
  currentMonthIso,
  escapeHtml,
  formatBytes,
  formatDate,
  formatMoney,
  openModal,
  roleTitle,
  showToast,
  statusLabel,
  todayIso,
  triggerTextDownload
} from './ComponentsView.js';
import { renderWorkspaceView } from './WorkspaceViews.js';

const MAX_MONEY_AMOUNT = 1000000000;
const MAX_AREA_SQM = 100000;
const MIN_CONTRACT_YEAR = 2000;
const MAX_CONTRACT_YEARS_AHEAD = 20;

/**
 * Представление оболочки, форм и модальных окон клиента (слой View в MVC, аналог ConsoleView в lab7).
 * Не обращается к сети или бизнес-модели напрямую; делегирует действия в колбэки контроллера.
 */
export class ShellView {
  constructor() {
    this.activePreviewUrl = null;
  }

  setServerInputs(ip, port) {
    const ipInput = document.getElementById('server-ip');
    const portInput = document.getElementById('server-port');
    if (ipInput) ipInput.value = ip;
    if (portInput) portInput.value = port;
  }

  getAuthConnectionInputs() {
    return {
      ip: document.getElementById('server-ip')?.value.trim() || '',
      port: document.getElementById('server-port')?.value.trim() || ''
    };
  }

  getLoginFormValues() {
    return {
      ...this.getAuthConnectionInputs(),
      login: document.getElementById('login-input')?.value.trim() || '',
      password: document.getElementById('password-input')?.value || ''
    };
  }

  setPingStatus(text, cssClass = 'meta-line') {
    const el = document.getElementById('ping-status');
    if (el) {
      el.className = cssClass;
      el.textContent = text;
    }
  }

  showLoginError(message) {
    const errBox = document.getElementById('login-error');
    if (!errBox) return;
    if (message) {
      errBox.textContent = message;
      errBox.classList.remove('hidden');
    } else {
      errBox.textContent = '';
      errBox.classList.add('hidden');
    }
  }

  resetAuthFormFields() {
    const passInput = document.getElementById('password-input');
    if (passInput) passInput.value = '';
    this.showLoginError('');
  }

  showWorkspace(user) {
    document.getElementById('auth-screen')?.classList.add('hidden');
    document.getElementById('app-shell')?.classList.remove('hidden');
    const nameEl = document.getElementById('sidebar-user-name');
    const roleEl = document.getElementById('sidebar-user-role');
    if (nameEl) nameEl.textContent = user.fullName;
    if (roleEl) roleEl.textContent = roleTitle(user.role);
  }

  showAuthScreen() {
    document.getElementById('app-shell')?.classList.add('hidden');
    document.getElementById('auth-screen')?.classList.remove('hidden');
  }

  closeSidebarMobile() {
    document.getElementById('sidebar')?.classList.remove('open');
  }

  updateNotificationsBadge(count) {
    const badge = document.getElementById('notif-unread-count');
    if (badge) badge.textContent = String(count);
  }

  renderNav(items, activeView, onSelectView) {
    const nav = document.getElementById('sidebar-nav');
    if (!nav) return;
    let lastSection = '';
    nav.innerHTML = items.map(item => {
      const header = item.section !== lastSection
        ? `<div class="nav-section-label">${escapeHtml(item.section)}</div>`
        : '';
      lastSection = item.section;
      return `
        ${header}
        <button type="button" class="nav-btn ${activeView === item.id ? 'active' : ''}" data-view="${item.id}">
          ${escapeHtml(item.label)}
        </button>
      `;
    }).join('');

    nav.querySelectorAll('.nav-btn').forEach(btn => {
      btn.addEventListener('click', () => onSelectView(btn.dataset.view));
    });
  }

  renderHeader(title, buttonsHtml, handlers = {}) {
    const titleEl = document.getElementById('page-title');
    if (titleEl) titleEl.textContent = title;
    const slot = document.getElementById('primary-action-slot');
    if (slot) {
      slot.innerHTML = buttonsHtml;
      const cta = document.getElementById('primary-cta');
      if (cta && handlers.onPrimary) {
        cta.addEventListener('click', handlers.onPrimary);
      }
      const sec = document.getElementById('secondary-cta');
      if (sec && handlers.onSecondary) {
        sec.addEventListener('click', handlers.onSecondary);
      }
    }
  }

  renderConflictBanner(message) {
    const banner = document.getElementById('conflict-banner');
    if (!banner) return;
    if (message) {
      const msgEl = document.getElementById('conflict-message');
      if (msgEl) msgEl.textContent = message;
      banner.classList.remove('hidden');
    } else {
      banner.classList.add('hidden');
    }
  }

  isEditingControlInMain() {
    const mainContent = document.getElementById('main-content');
    const activeEl = document.activeElement;
    return Boolean(activeEl && mainContent?.contains(activeEl) && ['INPUT', 'SELECT', 'TEXTAREA'].includes(activeEl.tagName));
  }

  renderMainWorkspace(state) {
    const mainContent = document.getElementById('main-content');
    if (!mainContent) return;
    const activeEl = document.activeElement;
    const activeId = activeEl?.id || null;
    const selStart = activeEl && 'selectionStart' in activeEl ? activeEl.selectionStart : null;
    const selEnd = activeEl && 'selectionEnd' in activeEl ? activeEl.selectionEnd : null;

    mainContent.innerHTML = renderWorkspaceView(state);

    if (activeId) {
      const restored = document.getElementById(activeId);
      if (restored) {
        restored.focus();
        if (selStart !== null && selEnd !== null && typeof restored.setSelectionRange === 'function') {
          restored.setSelectionRange(selStart, selEnd);
        }
      }
    }
  }

  bindAuthEvents({ onPing, onLoginSubmit }) {
    document.getElementById('ping-server-btn')?.addEventListener('click', onPing);
    document.getElementById('login-form')?.addEventListener('submit', (e) => {
      e.preventDefault();
      onLoginSubmit();
    });
  }

  bindShellEvents(handlers) {
    document.getElementById('change-password-btn')?.addEventListener('click', handlers.onChangePasswordClick);
    document.getElementById('logout-btn')?.addEventListener('click', handlers.onLogoutClick);
    document.getElementById('refresh-btn')?.addEventListener('click', handlers.onRefreshClick);
    document.getElementById('conflict-reload-btn')?.addEventListener('click', handlers.onConflictReloadClick);
    document.getElementById('notifications-btn')?.addEventListener('click', handlers.onNotificationsClick);
    document.getElementById('modal-close-btn')?.addEventListener('click', handlers.onModalClose);
    document.getElementById('modal-backdrop')?.addEventListener('click', (e) => {
      if (e.target.id === 'modal-backdrop') handlers.onModalClose();
    });
    document.addEventListener('keydown', (e) => {
      if (e.key === 'Escape' && !document.getElementById('modal-backdrop')?.classList.contains('hidden')) {
        handlers.onModalClose();
      }
    });
    document.getElementById('sidebar-open-btn')?.addEventListener('click', () => {
      document.getElementById('sidebar')?.classList.add('open');
    });
    document.getElementById('sidebar-close-btn')?.addEventListener('click', () => {
      this.closeSidebarMobile();
    });

    const mainContent = document.getElementById('main-content');
    if (mainContent) {
      mainContent.addEventListener('click', handlers.onContentClick);
      mainContent.addEventListener('change', handlers.onFilterChange);
      mainContent.addEventListener('input', handlers.onFilterInput);
      mainContent.addEventListener('keydown', handlers.onFilterKeydown);
    }
  }

  getAuditFilterInputs() {
    return {
      userLogin: document.getElementById('filter-audit-user')?.value.trim() || '',
      action: document.getElementById('filter-audit-action')?.value.trim() || '',
      dateFrom: document.getElementById('filter-audit-from')?.value || '',
      dateTo: document.getElementById('filter-audit-to')?.value || ''
    };
  }

  getBackupFileSelected() {
    return document.getElementById('backup-file-input')?.files?.[0] || null;
  }

  closeAllModals() {
    if (this.activePreviewUrl) {
      URL.revokeObjectURL(this.activePreviewUrl);
      this.activePreviewUrl = null;
    }
    const modalWin = document.getElementById('modal-window');
    if (modalWin) modalWin.classList.remove('modal-wide');
    closeModal();
  }

  showToast(message, isError = false) {
    showToast(message, isError);
  }

  downloadTextFile(fileName, content, mimeType) {
    triggerTextDownload(fileName, content, mimeType);
  }

  openConfirmModal(title, message, confirmLabel, onConfirm) {
    const body = openModal(title, `
      <div class="form-stack">
        <p style="margin:0;">${escapeHtml(message)}</p>
        <div style="display:flex; justify-content:flex-end; gap:10px; margin-top:8px;">
          <button type="button" id="confirm-cancel-btn" class="btn btn-outline btn-sm">Отмена</button>
          <button type="button" id="confirm-ok-btn" class="btn btn-danger btn-sm">${escapeHtml(confirmLabel)}</button>
        </div>
      </div>
    `);
    body.querySelector('#confirm-cancel-btn').addEventListener('click', () => this.closeAllModals());
    body.querySelector('#confirm-ok-btn').addEventListener('click', async () => {
      this.closeAllModals();
      await onConfirm();
    });
  }

  openChangePasswordModal(onSubmit) {
    const body = openModal('Смена пароля учётной записи', `
      <form id="change-password-form" class="form-stack">
        <div class="field"><label>Текущий пароль</label><input name="oldPassword" type="password" required /></div>
        <div class="field"><label>Новый пароль (от 6 символов)</label><input name="newPassword" type="password" minlength="6" required /></div>
        <div class="field"><label>Повторите новый пароль</label><input name="confirmPassword" type="password" minlength="6" required /></div>
        <button type="submit" class="btn btn-primary">Обновить пароль</button>
      </form>
    `);
    body.querySelector('#change-password-form').addEventListener('submit', async (e) => {
      e.preventDefault();
      const fd = new FormData(e.target);
      await onSubmit({
        oldPassword: String(fd.get('oldPassword') || ''),
        newPassword: String(fd.get('newPassword') || ''),
        confirmPassword: String(fd.get('confirmPassword') || '')
      });
    });
  }

  openTenantProfileModal(tenant, data) {
    document.getElementById('modal-window')?.classList.add('modal-wide');
    const st = statusLabel(tenant.status);
    const totalCharged = data.charges.reduce((acc, x) => acc + Number(x.chargeAmount || 0), 0);
    const totalPaid = data.charges.reduce((acc, x) => acc + Number(x.paidAmount || 0), 0);
    const totalDebt = data.charges.reduce((acc, x) => acc + Number(x.debtAmount || 0), 0);

    openModal(`Профиль арендатора: ${tenant.organizationName}`, `
      <div class="profile-grid">
        <div><span class="meta-line">ИНН / КПП:</span> <strong class="mono">${escapeHtml(tenant.inn)}${tenant.kpp ? ' / ' + escapeHtml(tenant.kpp) : ''}</strong></div>
        <div><span class="meta-line">Статус:</span> <span class="status-text ${st.cls}">${st.text}</span></div>
        <div><span class="meta-line">Категория:</span> <strong>${escapeHtml(tenant.businessCategory)}</strong></div>
        <div><span class="meta-line">Контактное лицо:</span> <strong>${escapeHtml(tenant.contactPerson)}</strong></div>
        <div><span class="meta-line">Телефон:</span> ${escapeHtml(tenant.phone)}</div>
        <div><span class="meta-line">E-mail:</span> ${escapeHtml(tenant.email)}</div>
      </div>

      <div class="kpi-grid grid-3" style="margin-bottom:14px;">
        <div class="surface-card"><div class="kpi-label">Начислено</div><div class="kpi-value" style="font-size:18px;">${formatMoney(totalCharged)}</div></div>
        <div class="surface-card"><div class="kpi-label">Оплачено</div><div class="kpi-value" style="font-size:18px;">${formatMoney(totalPaid)}</div></div>
        <div class="surface-card"><div class="kpi-label">Долг</div><div class="kpi-value" style="font-size:18px;">${formatMoney(totalDebt)}</div></div>
      </div>

      <div class="profile-section-title">Договоры аренды (${data.contracts.length})</div>
      <div class="table-wrap">
        ${data.contracts.length === 0 ? '<div class="empty-state" style="padding:16px;">Договоры отсутствуют</div>' : `
          <table><thead><tr><th>Номер</th><th>Помещение</th><th>Срок</th><th class="num-col">Плата/мес</th><th>Статус</th></tr></thead>
          <tbody>${data.contracts.map(c => `<tr><td class="mono">${escapeHtml(c.contractNumber)}</td><td>№${escapeHtml(c.premiseNumber)} (${c.premiseFloor} эт.)</td><td class="mono">${escapeHtml(c.startDate)} — ${escapeHtml(c.endDate)}</td><td class="num-col">${formatMoney(c.monthlyRent)}</td><td><span class="status-text ${statusLabel(c.status).cls}">${statusLabel(c.status).text}</span></td></tr>`).join('')}</tbody></table>
        `}
      </div>

      <div class="profile-section-title">Документы (${data.documents.length}) и обращения (${data.tickets.length})</div>
      <div class="meta-line">
        Документов в хранилище: <strong>${data.documents.length}</strong> · Открытых/в работе обращений: <strong>${data.tickets.filter(tk => tk.status === 'OPEN' || tk.status === 'IN_PROGRESS').length}</strong>
      </div>
    `);
  }

  openTenantModal(tenant, categories, onSubmit) {
    const isEdit = Boolean(tenant);
    const body = openModal(isEdit ? 'Редактирование арендатора' : 'Новый арендатор', `
      <form id="tenant-form" class="form-stack">
        <div class="field"><label>Наименование организации</label><input name="organizationName" required value="${escapeHtml(tenant?.organizationName || '')}" /></div>
        <div class="form-row-2">
          <div class="field"><label>ИНН</label><input name="inn" required pattern="\\d{10}|\\d{12}" title="10 или 12 цифр" value="${escapeHtml(tenant?.inn || '')}" /></div>
          <div class="field"><label>КПП</label><input name="kpp" pattern="(\\d{9})?" title="9 цифр или пусто" value="${escapeHtml(tenant?.kpp || '')}" /></div>
        </div>
        <div class="field"><label>Контактное лицо</label><input name="contactPerson" required value="${escapeHtml(tenant?.contactPerson || '')}" /></div>
        <div class="form-row-2">
          <div class="field"><label>Телефон</label><input name="phone" type="tel" required placeholder="+7 (812) 123-45-67" value="${escapeHtml(tenant?.phone || '')}" /></div>
          <div class="field"><label>E-mail</label><input name="email" type="email" required value="${escapeHtml(tenant?.email || '')}" /></div>
        </div>
        <div class="form-row-2">
          <div class="field"><label>Категория бизнеса</label>
            <select name="businessCategory">
              ${categories.map(c => `<option value="${escapeHtml(c.name)}" ${tenant?.businessCategory === c.name ? 'selected' : ''}>${escapeHtml(c.name)}</option>`).join('')}
            </select>
          </div>
          <div class="field"><label>Статус</label>
            <select name="status">
              <option value="ACTIVE" ${tenant?.status !== 'ARCHIVED' ? 'selected' : ''}>Активный</option>
              <option value="ARCHIVED" ${tenant?.status === 'ARCHIVED' ? 'selected' : ''}>В архиве</option>
            </select>
          </div>
        </div>
        <button type="submit" class="btn btn-primary">${isEdit ? 'Сохранить изменения' : 'Создать арендатора'}</button>
      </form>
    `);
    body.querySelector('#tenant-form').addEventListener('submit', async (e) => {
      e.preventDefault();
      const fd = new FormData(e.target);
      await onSubmit(Object.fromEntries(fd.entries()));
    });
  }

  openPremiseModal(premise, purposes, onSubmit) {
    const isEdit = Boolean(premise);
    const body = openModal(isEdit ? `Помещение №${premise.roomNumber}` : 'Новое помещение', `
      <form id="premise-form" class="form-stack">
        <div class="form-row-2">
          <div class="field"><label>Номер помещения</label><input name="roomNumber" required value="${escapeHtml(premise?.roomNumber || '')}" /></div>
          <div class="field"><label>Этаж</label><input name="floor" type="number" min="1" max="50" required value="${premise?.floor ?? 1}" /></div>
        </div>
        <div class="form-row-2">
          <div class="field"><label>Площадь, м²</label><input name="areaSqm" type="number" step="0.1" min="0.1" max="${MAX_AREA_SQM}" required value="${premise?.areaSqm ?? ''}" /></div>
          <div class="field"><label>Ставка за м², ₽</label><input name="baseRatePerSqm" type="number" step="0.01" min="0" max="${MAX_MONEY_AMOUNT}" required value="${premise?.baseRatePerSqm ?? ''}" /></div>
        </div>
        <div class="form-row-2">
          <div class="field"><label>Назначение</label>
            <select name="purpose">
              ${purposes.map(p => `<option value="${escapeHtml(p.name)}" ${premise?.purpose === p.name ? 'selected' : ''}>${escapeHtml(p.name)}</option>`).join('')}
            </select>
          </div>
          <div class="field"><label>Статус</label>
            <select name="status">
              <option value="FREE" ${premise?.status === 'FREE' ? 'selected' : ''}>Свободно</option>
              <option value="OCCUPIED" ${premise?.status === 'OCCUPIED' ? 'selected' : ''}>Занято</option>
              <option value="MAINTENANCE" ${premise?.status === 'MAINTENANCE' ? 'selected' : ''}>На ремонте</option>
            </select>
          </div>
        </div>
        <button type="submit" class="btn btn-primary">${isEdit ? 'Сохранить' : 'Добавить помещение'}</button>
      </form>
    `);
    body.querySelector('#premise-form').addEventListener('submit', async (e) => {
      e.preventDefault();
      const fd = new FormData(e.target);
      await onSubmit({
        roomNumber: fd.get('roomNumber'),
        floor: Number(fd.get('floor')),
        areaSqm: Number(fd.get('areaSqm')),
        baseRatePerSqm: Number(fd.get('baseRatePerSqm')),
        purpose: fd.get('purpose'),
        status: fd.get('status')
      });
    });
  }

  openCreateContractModal(tenants, premises, onSubmit) {
    const defaultRent = premises[0].monthlyRate;
    const startDef = todayIso();
    const endDef = addDaysIso(364);
    const minDate = `${MIN_CONTRACT_YEAR}-01-01`;
    const maxDate = `${new Date().getFullYear() + MAX_CONTRACT_YEARS_AHEAD}-12-31`;
    const body = openModal('Оформление договора аренды', `
      <form id="contract-form" class="form-stack">
        <div class="field"><label>Номер договора</label><input name="contractNumber" required placeholder="ДА-2026/015" /></div>
        <div class="field"><label>Арендатор</label>
          <select name="tenantId" required>
            ${tenants.map(t => `<option value="${t.id}">${escapeHtml(t.organizationName)}</option>`).join('')}
          </select>
        </div>
        <div class="field"><label>Свободное помещение</label>
          <select name="premiseId" required>
            ${premises.map(p => `<option value="${p.id}" data-rate="${p.monthlyRate}">№${escapeHtml(p.roomNumber)} (${p.floor} эт., ${p.areaSqm} м² — ${p.monthlyRate} ₽)</option>`).join('')}
          </select>
        </div>
        <div class="form-row-2">
          <div class="field"><label>Дата начала</label><input name="startDate" type="date" min="${minDate}" max="${maxDate}" required value="${startDef}" /></div>
          <div class="field"><label>Дата окончания</label><input name="endDate" type="date" min="${minDate}" max="${maxDate}" required value="${endDef}" /></div>
        </div>
        <div class="field"><label>Ежемесячная арендная плата, ₽</label><input name="monthlyRent" type="number" step="0.01" min="0.01" max="${MAX_MONEY_AMOUNT}" required value="${defaultRent}" /></div>
        <div class="field"><label>Порядок расчётов</label><input name="paymentTerms" required value="Предоплата до 5 числа каждого месяца" /></div>
        <button type="submit" class="btn btn-primary">Оформить договор</button>
      </form>
    `);
    const premiseSelect = body.querySelector('[name="premiseId"]');
    const rentInput = body.querySelector('[name="monthlyRent"]');
    premiseSelect.addEventListener('change', () => {
      const selected = premiseSelect.options[premiseSelect.selectedIndex];
      if (selected?.dataset?.rate) {
        rentInput.value = selected.dataset.rate;
      }
    });
    body.querySelector('#contract-form').addEventListener('submit', async (e) => {
      e.preventDefault();
      const fd = new FormData(e.target);
      await onSubmit({
        contractNumber: fd.get('contractNumber'),
        tenantId: Number(fd.get('tenantId')),
        premiseId: Number(fd.get('premiseId')),
        startDate: fd.get('startDate'),
        endDate: fd.get('endDate'),
        monthlyRent: Number(fd.get('monthlyRent')),
        paymentTerms: fd.get('paymentTerms')
      });
    });
  }

  openEditContractModal(contract, onSubmit) {
    const minDate = `${MIN_CONTRACT_YEAR}-01-01`;
    const maxDate = `${new Date().getFullYear() + MAX_CONTRACT_YEARS_AHEAD}-12-31`;
    const body = openModal(`Договор ${contract.contractNumber}`, `
      <form id="contract-edit-form" class="form-stack">
        <div class="form-row-2">
          <div class="field"><label>Дата начала</label><input name="startDate" type="date" min="${minDate}" max="${maxDate}" required value="${escapeHtml(contract.startDate)}" /></div>
          <div class="field"><label>Дата окончания</label><input name="endDate" type="date" min="${minDate}" max="${maxDate}" required value="${escapeHtml(contract.endDate)}" /></div>
        </div>
        <div class="field"><label>Арендная плата, ₽</label><input name="monthlyRent" type="number" step="0.01" min="0.01" max="${MAX_MONEY_AMOUNT}" required value="${contract.monthlyRent}" /></div>
        <div class="field"><label>Порядок расчётов</label><input name="paymentTerms" required value="${escapeHtml(contract.paymentTerms)}" /></div>
        <div class="field"><label>Статус</label>
          <select name="status">
            <option value="DRAFT" ${contract.status === 'DRAFT' ? 'selected' : ''}>Черновик</option>
            <option value="ACTIVE" ${contract.status === 'ACTIVE' ? 'selected' : ''}>Действует</option>
            <option value="EXPIRED" ${contract.status === 'EXPIRED' ? 'selected' : ''}>Истёк</option>
            <option value="TERMINATED" ${contract.status === 'TERMINATED' ? 'selected' : ''}>Расторгнут</option>
          </select>
        </div>
        <button type="submit" class="btn btn-primary">Сохранить изменения</button>
      </form>
    `);
    body.querySelector('#contract-edit-form').addEventListener('submit', async (e) => {
      e.preventDefault();
      const fd = new FormData(e.target);
      await onSubmit({
        startDate: fd.get('startDate'),
        endDate: fd.get('endDate'),
        monthlyRent: Number(fd.get('monthlyRent')),
        paymentTerms: fd.get('paymentTerms'),
        status: fd.get('status')
      });
    });
  }

  openRenewContractModal(contract, defaultNewEnd, onSubmit) {
    const minDate = `${MIN_CONTRACT_YEAR}-01-01`;
    const maxDate = `${new Date().getFullYear() + MAX_CONTRACT_YEARS_AHEAD}-12-31`;
    const body = openModal(`Продление договора ${contract.contractNumber}`, `
      <form id="contract-renew-form" class="form-stack">
        <div class="meta-line">Арендатор: <strong>${escapeHtml(contract.tenantName)}</strong> · Помещение №${escapeHtml(contract.premiseNumber)} · Текущее окончание: <strong class="mono">${escapeHtml(contract.endDate)}</strong></div>
        <div class="field"><label>Новая дата окончания</label><input name="newEndDate" type="date" min="${minDate}" max="${maxDate}" required value="${escapeHtml(defaultNewEnd)}" /></div>
        <div class="field"><label>Ежемесячная арендная плата, ₽</label><input name="monthlyRent" type="number" step="0.01" min="0.01" max="${MAX_MONEY_AMOUNT}" required value="${contract.monthlyRent}" /></div>
        <div class="field"><label>Порядок расчётов</label><input name="paymentTerms" required value="${escapeHtml(contract.paymentTerms)}" /></div>
        <button type="submit" class="btn btn-primary">Продлить договор</button>
      </form>
    `);
    body.querySelector('#contract-renew-form').addEventListener('submit', async (e) => {
      e.preventDefault();
      const fd = new FormData(e.target);
      await onSubmit({
        newEndDate: fd.get('newEndDate'),
        monthlyRent: Number(fd.get('monthlyRent')),
        paymentTerms: fd.get('paymentTerms')
      });
    });
  }

  openUploadDocumentModal({ existingDoc, isTenant, docTypes, tenants, contracts, maxUploadBytes, onSubmit }) {
    const body = openModal(existingDoc ? `Новая версия: ${existingDoc.title}` : 'Загрузка документа в хранилище', `
      <form id="doc-upload-form" class="form-stack">
        ${existingDoc ? '' : `
          <div class="field"><label>Название документа</label><input name="title" required placeholder="Договор аренды №..." /></div>
          <div class="field"><label>Тип документа</label>
            <select name="docType">
              ${docTypes.map(d => `<option value="${escapeHtml(d.name)}">${escapeHtml(d.name)}</option>`).join('')}
            </select>
          </div>
          ${isTenant ? '' : `
            <div class="field"><label>Арендатор</label>
              <select name="tenantId" required>
                ${tenants.map(t => `<option value="${t.id}">${escapeHtml(t.organizationName)}</option>`).join('')}
              </select>
            </div>
          `}
          <div class="field"><label>Договор (необязательно)</label>
            <select name="contractId">
              <option value="">Без привязки к договору</option>
              ${contracts.map(c => `<option value="${c.id}" data-tenant-id="${c.tenantId}">${escapeHtml(c.contractNumber)} — ${escapeHtml(c.tenantName)}</option>`).join('')}
            </select>
          </div>
        `}
        <div class="field"><label>Комментарий к версии</label><input name="comment" value="${existingDoc ? 'Обновлённая редакция' : 'Первичная редакция'}" /></div>
        <div class="field"><label>Файл документа (до ${Math.round(maxUploadBytes / (1024 * 1024))} МБ)</label><input name="file" type="file" required /></div>
        <div id="upload-progress-wrap" class="hidden">
          <div class="meta-line" id="upload-progress-text" style="margin-bottom:4px;">Загрузка файла: 0%</div>
          <div class="progress-track"><div id="upload-progress-bar" class="progress-fill"></div></div>
        </div>
        <button type="submit" class="btn btn-primary">Загрузить документ</button>
      </form>
    `);

    if (!existingDoc && !isTenant) {
      const tenantSel = body.querySelector('[name="tenantId"]');
      const contractSel = body.querySelector('[name="contractId"]');
      contractSel.addEventListener('change', () => {
        const opt = contractSel.options[contractSel.selectedIndex];
        if (opt?.dataset?.tenantId) {
          tenantSel.value = opt.dataset.tenantId;
        }
      });
    }

    const wrap = body.querySelector('#upload-progress-wrap');
    const bar = body.querySelector('#upload-progress-bar');
    const txt = body.querySelector('#upload-progress-text');

    body.querySelector('#doc-upload-form').addEventListener('submit', async (e) => {
      e.preventDefault();
      const fd = new FormData(e.target);
      await onSubmit({
        file: fd.get('file'),
        docType: existingDoc ? existingDoc.docType : fd.get('docType'),
        title: existingDoc ? existingDoc.title : fd.get('title'),
        tenantId: existingDoc ? existingDoc.tenantId : (isTenant ? null : Number(fd.get('tenantId'))),
        contractId: existingDoc ? existingDoc.contractId : (fd.get('contractId') ? Number(fd.get('contractId')) : null),
        comment: fd.get('comment'),
        setProgress: (pct) => {
          wrap.classList.remove('hidden');
          bar.style.width = `${pct}%`;
          txt.textContent = `Загрузка файла: ${pct}%`;
        }
      });
    });
  }

  openEditDocumentModal(doc, docTypes, contracts, onSubmit) {
    const body = openModal(`Редактирование документа: ${doc.title}`, `
      <form id="doc-meta-form" class="form-stack">
        <div class="field"><label>Название документа</label><input name="title" required value="${escapeHtml(doc.title)}" /></div>
        <div class="field"><label>Тип документа</label>
          <select name="docType">
            ${docTypes.map(d => `<option value="${escapeHtml(d.name)}" ${doc.docType === d.name ? 'selected' : ''}>${escapeHtml(d.name)}</option>`).join('')}
          </select>
        </div>
        <div class="field"><label>Договор</label>
          <select name="contractId">
            <option value="">Без привязки к договору</option>
            ${contracts.map(c => `<option value="${c.id}" ${Number(doc.contractId) === Number(c.id) ? 'selected' : ''}>${escapeHtml(c.contractNumber)}</option>`).join('')}
          </select>
        </div>
        <button type="submit" class="btn btn-primary">Сохранить</button>
      </form>
    `);
    body.querySelector('#doc-meta-form').addEventListener('submit', async (e) => {
      e.preventDefault();
      const fd = new FormData(e.target);
      await onSubmit({
        title: fd.get('title'),
        docType: fd.get('docType'),
        contractId: fd.get('contractId') ? Number(fd.get('contractId')) : null
      });
    });
  }

  openVersionsModal(docId, versions, { onPreview, onDownload }) {
    document.getElementById('modal-window')?.classList.add('modal-wide');
    const body = openModal('История версий документа', `
      <div class="table-wrap">
        <table>
          <thead><tr><th>Версия</th><th>Файл и SHA-256</th><th>Размер</th><th>Автор</th><th>Дата</th><th></th></tr></thead>
          <tbody>
            ${versions.map(v => `
              <tr>
                <td class="mono">v${v.versionNumber}</td>
                <td>
                  ${escapeHtml(v.fileName)}
                  <div class="meta-line">${escapeHtml(v.comment || '')}</div>
                  ${v.sha256Hash ? `<div class="meta-line mono">SHA-256: ${escapeHtml(v.sha256Hash.slice(0, 16))}…</div>` : ''}
                </td>
                <td class="mono">${formatBytes(v.fileSize)}</td>
                <td>${escapeHtml(v.authorName)}</td>
                <td class="mono">${formatDate(v.uploadedAt)}</td>
                <td>
                  <div style="display:flex; gap:6px;">
                    <button class="btn btn-outline btn-sm" data-ver-preview="${v.versionNumber}">Просмотр</button>
                    <button class="btn btn-outline btn-sm" data-ver-dl="${v.versionNumber}">Скачать</button>
                  </div>
                </td>
              </tr>
            `).join('')}
          </tbody>
        </table>
      </div>
    `);
    body.querySelectorAll('[data-ver-preview]').forEach(btn => {
      btn.addEventListener('click', () => onPreview(docId, Number(btn.dataset.verPreview)));
    });
    body.querySelectorAll('[data-ver-dl]').forEach(btn => {
      btn.addEventListener('click', () => onDownload(docId, Number(btn.dataset.verDl)));
    });
  }

  openDocumentPreviewModal({ blob, fileName, mimeType, textContent, onDownload }) {
    document.getElementById('modal-window')?.classList.add('modal-wide');
    if (this.activePreviewUrl) {
      URL.revokeObjectURL(this.activePreviewUrl);
    }
    const url = URL.createObjectURL(blob);
    this.activePreviewUrl = url;
    const lower = (fileName || '').toLowerCase();

    let viewer = '';
    if (mimeType.startsWith('image/') || /\.(png|jpe?g|gif|webp|svg)$/.test(lower)) {
      viewer = `<img class="doc-preview-img" src="${url}" alt="${escapeHtml(fileName)}" />`;
    } else if (mimeType === 'application/pdf' || lower.endsWith('.pdf')) {
      viewer = `<iframe class="doc-preview-frame" src="${url}" title="${escapeHtml(fileName)}"></iframe>`;
    } else if (textContent !== null) {
      viewer = `<pre class="doc-preview-text">${escapeHtml(textContent)}</pre>`;
    } else {
      viewer = `<div class="empty-state">Предпросмотр недоступен для данного типа файла. Вы можете скачать его.</div>`;
    }

    const body = openModal(`Предпросмотр: ${fileName}`, `
      <div class="form-stack">
        ${viewer}
        <div style="display:flex; justify-content:flex-end;">
          <button type="button" id="preview-dl-btn" class="btn btn-primary btn-sm">Скачать файл</button>
        </div>
      </div>
    `);
    body.querySelector('#preview-dl-btn').addEventListener('click', onDownload);
  }

  openCreateChargeModal(contracts, onSubmit) {
    const defaultAmount = contracts[0].monthlyRent;
    const periodDef = currentMonthIso();
    const dueDef = addDaysIso(10);
    const body = openModal('Новое арендное начисление', `
      <form id="charge-form" class="form-stack">
        <div class="field"><label>Договор аренды</label>
          <select name="contractId" required>
            ${contracts.map(c => `<option value="${c.id}" data-rent="${c.monthlyRent}">${escapeHtml(c.contractNumber)} — ${escapeHtml(c.tenantName)} (${c.monthlyRent} ₽)</option>`).join('')}
          </select>
        </div>
        <div class="form-row-2">
          <div class="field"><label>Период (ГГГГ-ММ)</label><input name="period" required pattern="\\d{4}-(0[1-9]|1[0-2])" value="${periodDef}" /></div>
          <div class="field"><label>Срок оплаты</label><input name="dueDate" type="date" required value="${dueDef}" /></div>
        </div>
        <div class="field"><label>Сумма начисления, ₽</label><input name="chargeAmount" type="number" step="0.01" min="0.01" max="${MAX_MONEY_AMOUNT}" required value="${defaultAmount}" /></div>
        <div class="field"><label>Примечание</label><input name="notes" placeholder="Ежемесячная арендная плата" /></div>
        <button type="submit" class="btn btn-primary">Сформировать начисление</button>
      </form>
    `);
    const contractSel = body.querySelector('[name="contractId"]');
    const amountInput = body.querySelector('[name="chargeAmount"]');
    contractSel.addEventListener('change', () => {
      const selected = contractSel.options[contractSel.selectedIndex];
      if (selected?.dataset?.rent) {
        amountInput.value = selected.dataset.rent;
      }
    });
    body.querySelector('#charge-form').addEventListener('submit', async (e) => {
      e.preventDefault();
      const fd = new FormData(e.target);
      await onSubmit({
        contractId: Number(fd.get('contractId')),
        period: fd.get('period'),
        dueDate: fd.get('dueDate'),
        chargeAmount: Number(fd.get('chargeAmount')),
        notes: fd.get('notes')
      });
    });
  }

  openBatchChargeModal(onSubmit) {
    const periodDef = currentMonthIso();
    const dueDef = addDaysIso(10);
    const body = openModal('Пакетное начисление за месяц', `
      <form id="batch-charge-form" class="form-stack">
        <div class="meta-line">Счета будут сформированы автоматически по всем действующим договорам аренды (уже созданные за период будут пропущены).</div>
        <div class="form-row-2">
          <div class="field"><label>Период (ГГГГ-ММ)</label><input name="period" required pattern="\\d{4}-(0[1-9]|1[0-2])" value="${periodDef}" /></div>
          <div class="field"><label>Срок оплаты</label><input name="dueDate" type="date" required value="${dueDef}" /></div>
        </div>
        <div class="field"><label>Примечание</label><input name="notes" value="Ежемесячное начисление" /></div>
        <button type="submit" class="btn btn-primary">Сформировать счета</button>
      </form>
    `);
    body.querySelector('#batch-charge-form').addEventListener('submit', async (e) => {
      e.preventDefault();
      const fd = new FormData(e.target);
      await onSubmit({
        period: fd.get('period'),
        dueDate: fd.get('dueDate'),
        notes: fd.get('notes')
      });
    });
  }

  openPaymentModal(cp, onSubmit) {
    const debt = Number(cp.debtAmount || 0);
    const body = openModal(`Оплата по счёту ${cp.period}`, `
      <form id="payment-form" class="form-stack">
        <div class="meta-line">Арендатор: <strong>${escapeHtml(cp.tenantName)}</strong> · Начислено: <strong>${formatMoney(cp.chargeAmount)}</strong> · Остаток к оплате: <strong>${formatMoney(debt)}</strong></div>
        <div class="form-row-2">
          <div class="field"><label>Сумма платежа, ₽</label><input id="payment-amount-input" name="paymentAmount" type="number" step="0.01" min="0.01" required value="${debt}" /></div>
          <div class="field"><label>Дата оплаты</label><input name="paidDate" type="date" required value="${todayIso()}" /></div>
        </div>
        <div id="payment-hint" class="meta-line"></div>
        <div class="field"><label>Комментарий</label><input name="notes" placeholder="Платёжное поручение №..." /></div>
        <button type="submit" class="btn btn-primary">Зафиксировать платёж</button>
      </form>
    `);

    const amountInput = body.querySelector('#payment-amount-input');
    const hintBox = body.querySelector('#payment-hint');
    const updateHint = () => {
      const val = Number(amountInput.value);
      if (!Number.isFinite(val) || val <= 0) {
        hintBox.className = 'meta-line status-danger';
        hintBox.textContent = 'Введите сумму платежа больше нуля.';
        return;
      }
      if (val > debt + 0.009) {
        const overpay = Math.round((val - debt) * 100) / 100;
        hintBox.className = 'meta-line status-danger';
        hintBox.textContent = `Переплата сверх начисленной суммы: ${formatMoney(overpay)} (максимально к оплате: ${formatMoney(debt)}).`;
      } else if (val < debt - 0.009) {
        const shortfall = Math.round((debt - val) * 100) / 100;
        hintBox.className = 'meta-line status-warn';
        hintBox.textContent = `Нехватка средств для полного закрытия счёта: ${formatMoney(shortfall)} (счёт будет оплачен частично).`;
      } else {
        hintBox.className = 'meta-line status-ok';
        hintBox.textContent = 'Сумма соответствует остатку задолженности — счёт будет полностью погашен.';
      }
    };
    amountInput.addEventListener('input', updateHint);
    updateHint();

    body.querySelector('#payment-form').addEventListener('submit', async (e) => {
      e.preventDefault();
      const fd = new FormData(e.target);
      await onSubmit({
        paymentAmount: Number(fd.get('paymentAmount')),
        paidDate: fd.get('paidDate'),
        notes: fd.get('notes')
      });
    });
  }

  openPaymentHistoryModal(cp) {
    const txs = cp.transactions || [];
    openModal(`История платежей по счёту ${cp.period}`, `
      <div class="form-stack">
        <div class="meta-line">Договор <strong class="mono">${escapeHtml(cp.contractNumber)}</strong> · ${escapeHtml(cp.tenantName)} · Начислено: <strong>${formatMoney(cp.chargeAmount)}</strong> · Оплачено: <strong>${formatMoney(cp.paidAmount)}</strong></div>
        ${txs.length === 0
          ? '<div class="empty-state">По данному счёту ещё не было поступлений.</div>'
          : `<div class="table-wrap"><table>
              <thead><tr><th>Дата оплаты</th><th class="num-col">Сумма</th><th>Примечание</th><th>Принял</th></tr></thead>
              <tbody>${txs.map(tx => `<tr><td class="mono">${escapeHtml(tx.paidDate)}</td><td class="num-col"><strong>${formatMoney(tx.amount)}</strong></td><td>${escapeHtml(tx.notes || '—')}</td><td>${escapeHtml(tx.recordedByName || '—')}</td></tr>`).join('')}</tbody>
            </table></div>`}
      </div>
    `);
  }

  openInvoiceModal(cp) {
    document.getElementById('modal-window')?.classList.add('modal-wide');
    const st = statusLabel(cp.status);
    const invNum = `СЧ-${String(cp.period || '').replace('-', '')}/${cp.id}`;
    const body = openModal(`Счёт на оплату ${invNum}`, `
      <div class="form-stack">
        <div class="invoice-box">
          <div class="invoice-header">
            <div>
              <div style="font-size:18px; font-weight:700;">Счёт на оплату ${escapeHtml(invNum)}</div>
              <div class="meta-line">Период: <strong class="mono">${escapeHtml(cp.period)}</strong> · Срок оплаты: <strong class="mono">${escapeHtml(cp.dueDate)}</strong></div>
            </div>
            <span class="status-text ${st.cls}">${st.text}</span>
          </div>
          <div class="form-row-2" style="margin-bottom:14px;">
            <div><div class="meta-line">Получатель</div><strong>Администрация ТРЦ «Атриум»</strong></div>
            <div><div class="meta-line">Плательщик</div><strong>${escapeHtml(cp.tenantName)}</strong></div>
          </div>
          <div class="table-wrap" style="margin-bottom:12px;">
            <table>
              <thead><tr><th>Назначение платежа</th><th class="num-col">Начислено</th><th class="num-col">Оплачено</th><th class="num-col">Остаток к оплате</th></tr></thead>
              <tbody>
                <tr>
                  <td>Арендная плата за ${escapeHtml(cp.period)} по договору <span class="mono">${escapeHtml(cp.contractNumber)}</span></td>
                  <td class="num-col">${formatMoney(cp.chargeAmount)}</td>
                  <td class="num-col">${formatMoney(cp.paidAmount)}</td>
                  <td class="num-col"><strong>${formatMoney(cp.debtAmount)}</strong></td>
                </tr>
              </tbody>
            </table>
          </div>
          <div class="meta-line">${escapeHtml(cp.notes || 'Согласно условиям действующего договора аренды')}</div>
        </div>
        <div class="no-print" style="display:flex; justify-content:flex-end;">
          <button type="button" id="print-invoice-btn" class="btn btn-primary btn-sm">Распечатать / Сохранить PDF</button>
        </div>
      </div>
    `);
    body.querySelector('#print-invoice-btn').addEventListener('click', () => {
      window.print();
    });
  }

  openCreateTicketModal(isTenant, tenants, onSubmit) {
    const body = openModal('Новое обращение в администрацию ТРЦ', `
      <form id="ticket-form" class="form-stack">
        ${isTenant ? '' : `
          <div class="field"><label>Арендатор</label>
            <select name="tenantId" required>
              ${tenants.map(t => `<option value="${t.id}">${escapeHtml(t.organizationName)}</option>`).join('')}
            </select>
          </div>
        `}
        <div class="field"><label>Тема</label><input name="subject" required placeholder="Краткая суть обращения" /></div>
        <div class="field"><label>Приоритет</label>
          <select name="priority">
            <option value="LOW">Низкий</option>
            <option value="MEDIUM" selected>Средний</option>
            <option value="HIGH">Высокий</option>
            <option value="URGENT">Срочный</option>
          </select>
        </div>
        <div class="field"><label>Подробное описание</label><textarea name="description" rows="4" required></textarea></div>
        <button type="submit" class="btn btn-primary">Отправить обращение</button>
      </form>
    `);
    body.querySelector('#ticket-form').addEventListener('submit', async (e) => {
      e.preventDefault();
      const fd = new FormData(e.target);
      await onSubmit({
        tenantId: isTenant ? null : Number(fd.get('tenantId')),
        subject: fd.get('subject'),
        priority: fd.get('priority'),
        description: fd.get('description')
      });
    });
  }

  renderTicketCommentsHtml(comments, role, userId) {
    if (!comments || comments.length === 0) {
      return '<div class="meta-line">Сообщений пока нет.</div>';
    }
    return comments.map(c => {
      const canDelete = role !== 'TENANT' || Number(c.authorUserId) === Number(userId);
      return `
        <div style="border:1px solid var(--border-hairline); border-radius:8px; padding:10px;">
          <div style="display:flex; justify-content:space-between; align-items:center; gap:8px;">
            <div class="meta-line"><strong>${escapeHtml(c.authorName)}</strong> · ${escapeHtml(roleTitle(c.authorRole))}</div>
            ${canDelete ? `<button type="button" class="btn btn-outline btn-sm" data-delete-comment="${c.id}">Удалить</button>` : ''}
          </div>
          <div style="margin-top:4px;">${escapeHtml(c.message)}</div>
        </div>
      `;
    }).join('');
  }

  updateTicketThreadDom(tk, role, userId) {
    const metaEl = document.getElementById('ticket-modal-meta');
    const listEl = document.getElementById('ticket-comments-list');
    if (metaEl) {
      metaEl.textContent = `${tk.tenantName} · Статус: ${statusLabel(tk.status).text} · Приоритет: ${statusLabel(tk.priority).text}`;
    }
    if (listEl) {
      listEl.innerHTML = this.renderTicketCommentsHtml(tk.comments || [], role, userId);
      listEl.scrollTop = listEl.scrollHeight;
    }
  }

  openTicketThreadModal(tk, role, userId, { onSendComment, onDeleteComment }) {
    const body = openModal(`Обращение #${tk.id}: ${tk.subject}`, `
      <div class="form-stack">
        <div id="ticket-modal-meta" class="meta-line">${escapeHtml(tk.tenantName)} · Статус: ${statusLabel(tk.status).text} · Приоритет: ${statusLabel(tk.priority).text}</div>
        <p style="margin:0; padding:12px; background:var(--bg-subtle); border-radius:8px;">${escapeHtml(tk.description)}</p>
        <div id="ticket-comments-list" style="display:flex; flex-direction:column; gap:8px; max-height:240px; overflow-y:auto;">
          ${this.renderTicketCommentsHtml(tk.comments || [], role, userId)}
        </div>
        <form id="comment-form" class="form-stack">
          <div class="field"><label>Новый комментарий</label><textarea name="message" rows="2" required></textarea></div>
          <button type="submit" class="btn btn-primary btn-sm">Отправить комментарий</button>
        </form>
      </div>
    `);

    const listEl = body.querySelector('#ticket-comments-list');
    listEl.scrollTop = listEl.scrollHeight;

    listEl.addEventListener('click', async (e) => {
      const delBtn = e.target.closest('[data-delete-comment]');
      if (!delBtn) return;
      await onDeleteComment(Number(delBtn.dataset.deleteComment));
    });

    body.querySelector('#comment-form').addEventListener('submit', async (e) => {
      e.preventDefault();
      const formEl = e.target;
      const textarea = formEl.querySelector('textarea[name="message"]');
      const msg = textarea.value.trim();
      if (!msg) return;
      await onSendComment(msg);
      textarea.value = '';
    });
  }

  openTicketStatusModal(tk, staffUsers, onSubmit) {
    const body = openModal(`Статус обращения #${tk.id}`, `
      <form id="ticket-status-form" class="form-stack">
        <div class="field"><label>Статус</label>
          <select name="status">
            <option value="OPEN" ${tk.status === 'OPEN' ? 'selected' : ''}>Открыто</option>
            <option value="IN_PROGRESS" ${tk.status === 'IN_PROGRESS' ? 'selected' : ''}>В работе</option>
            <option value="RESOLVED" ${tk.status === 'RESOLVED' ? 'selected' : ''}>Решено</option>
            <option value="CLOSED" ${tk.status === 'CLOSED' ? 'selected' : ''}>Закрыто</option>
          </select>
        </div>
        <div class="field"><label>Приоритет</label>
          <select name="priority">
            <option value="LOW" ${tk.priority === 'LOW' ? 'selected' : ''}>Низкий</option>
            <option value="MEDIUM" ${tk.priority === 'MEDIUM' ? 'selected' : ''}>Средний</option>
            <option value="HIGH" ${tk.priority === 'HIGH' ? 'selected' : ''}>Высокий</option>
            <option value="URGENT" ${tk.priority === 'URGENT' ? 'selected' : ''}>Срочный</option>
          </select>
        </div>
        <div class="field"><label>Назначить сотрудника</label>
          <select name="assignedStaffId">
            <option value="">Не назначен</option>
            ${staffUsers.map(u => `<option value="${u.id}" ${Number(tk.assignedStaffId) === Number(u.id) ? 'selected' : ''}>${escapeHtml(u.fullName)} (${escapeHtml(u.login)})</option>`).join('')}
          </select>
        </div>
        <button type="submit" class="btn btn-primary">Сохранить</button>
      </form>
    `);
    body.querySelector('#ticket-status-form').addEventListener('submit', async (e) => {
      e.preventDefault();
      const fd = new FormData(e.target);
      await onSubmit({
        status: fd.get('status'),
        priority: fd.get('priority'),
        assignedStaffId: fd.get('assignedStaffId') ? Number(fd.get('assignedStaffId')) : null
      });
    });
  }

  openUserModal(user, currentUserId, tenants, onSubmit) {
    const isEdit = Boolean(user);
    const isSelf = isEdit && user.id === currentUserId;
    const currentRole = user?.role || 'STAFF';

    const body = openModal(isEdit ? `Редактирование: ${user.login}` : 'Создание учётной записи', `
      <form id="user-form" class="form-stack">
        <div class="form-row-2">
          <div class="field"><label>Логин</label><input name="login" ${isEdit ? 'disabled' : 'required'} value="${escapeHtml(user?.login || '')}" /></div>
          <div class="field"><label>${isEdit ? 'Новый пароль (необязательно)' : 'Пароль'}</label><input name="password" type="password" ${isEdit ? '' : 'required'} placeholder="${isEdit ? 'Без изменений' : ''}" /></div>
        </div>
        <div class="field"><label>ФИО</label><input name="fullName" required value="${escapeHtml(user?.fullName || '')}" /></div>
        <div class="form-row-2">
          <div class="field"><label>Роль</label>
            <select name="role" ${isSelf ? 'disabled' : ''}>
              <option value="STAFF" ${currentRole === 'STAFF' ? 'selected' : ''}>Сотрудник ТРЦ</option>
              <option value="TENANT" ${currentRole === 'TENANT' ? 'selected' : ''}>Арендатор</option>
              <option value="ADMIN" ${currentRole === 'ADMIN' ? 'selected' : ''}>Администратор</option>
            </select>
          </div>
          <div class="field"><label>Привязка к арендатору</label>
            <select name="tenantId" ${currentRole !== 'TENANT' ? 'disabled' : ''}>
              <option value="">Не привязан</option>
              ${tenants.map(t => `<option value="${t.id}" ${Number(user?.tenantId) === Number(t.id) ? 'selected' : ''}>${escapeHtml(t.organizationName)}</option>`).join('')}
            </select>
          </div>
        </div>
        <button type="submit" class="btn btn-primary">${isEdit ? 'Сохранить изменения' : 'Создать учётную запись'}</button>
      </form>
    `);
    const roleSelect = body.querySelector('[name="role"]');
    const tenantSelect = body.querySelector('[name="tenantId"]');
    roleSelect.addEventListener('change', () => {
      const isTenantRole = roleSelect.value === 'TENANT';
      tenantSelect.disabled = !isTenantRole;
      if (!isTenantRole) tenantSelect.value = '';
    });

    body.querySelector('#user-form').addEventListener('submit', async (e) => {
      e.preventDefault();
      const fd = new FormData(e.target);
      const role = isSelf ? user.role : fd.get('role');
      const tenantIdVal = role === 'TENANT' ? tenantSelect.value : '';
      await onSubmit({
        login: fd.get('login'),
        password: fd.get('password'),
        fullName: fd.get('fullName'),
        role,
        tenantId: role === 'TENANT' && tenantIdVal ? Number(tenantIdVal) : null
      });
    });
  }

  openDirectoryModal(item, onSubmit) {
    const isEdit = Boolean(item);
    const body = openModal(isEdit ? 'Редактирование записи справочника' : 'Новая запись справочника', `
      <form id="dir-form" class="form-stack">
        <div class="field"><label>Тип справочника</label>
          <select name="dirType" ${isEdit ? 'disabled' : ''}>
            <option value="DOCUMENT_TYPE" ${item?.dirType === 'DOCUMENT_TYPE' ? 'selected' : ''}>Тип документа</option>
            <option value="PREMISE_PURPOSE" ${item?.dirType === 'PREMISE_PURPOSE' ? 'selected' : ''}>Назначение помещения</option>
            <option value="BUSINESS_CATEGORY" ${item?.dirType === 'BUSINESS_CATEGORY' ? 'selected' : ''}>Категория арендатора</option>
          </select>
        </div>
        <div class="form-row-2">
          <div class="field"><label>Код</label><input name="code" ${isEdit ? 'disabled' : 'required'} placeholder="CUSTOM_CODE" value="${escapeHtml(item?.code || '')}" /></div>
          <div class="field"><label>Наименование</label><input name="name" required value="${escapeHtml(item?.name || '')}" /></div>
        </div>
        <div class="field"><label>Описание</label><input name="description" value="${escapeHtml(item?.description || '')}" /></div>
        ${isEdit ? `
          <label style="display:flex; align-items:center; gap:8px; font-size:13px;">
            <input name="active" type="checkbox" ${item.active ? 'checked' : ''} />
            Запись активна (доступна в списках)
          </label>
        ` : ''}
        <button type="submit" class="btn btn-primary">${isEdit ? 'Сохранить' : 'Добавить'}</button>
      </form>
    `);
    body.querySelector('#dir-form').addEventListener('submit', async (e) => {
      e.preventDefault();
      const fd = new FormData(e.target);
      await onSubmit({
        dirType: fd.get('dirType'),
        code: fd.get('code'),
        name: fd.get('name'),
        description: fd.get('description'),
        active: isEdit ? body.querySelector('[name="active"]').checked : true
      });
    });
  }

  openNotificationsModal(items, { onGotoNotif, onReadNotif, onReadAllNotifs }) {
    const unreadCount = items.filter(n => !n.read).length;
    const body = openModal('Уведомления', items.length === 0
      ? '<div class="empty-state">Уведомлений пока нет.</div>'
      : `
        <div style="display:flex; flex-direction:column; gap:10px;">
          ${unreadCount > 0 ? `
            <div style="display:flex; justify-content:flex-end;">
              <button id="notif-read-all-btn" class="btn btn-outline btn-sm" type="button">Прочитать все (${unreadCount})</button>
            </div>
          ` : ''}
          ${items.map(n => `
            <div style="border:1px solid var(--border-hairline); border-radius:8px; padding:12px; opacity:${n.read ? '0.65' : '1'};">
              <div style="display:flex; justify-content:space-between; align-items:center; gap:10px;">
                <strong>${escapeHtml(n.title)}</strong>
                <div style="display:flex; gap:6px; flex-shrink:0;">
                  <button class="btn btn-primary btn-sm" data-goto-notif="${n.id}">Перейти</button>
                  ${n.read ? '<span class="meta-line" style="align-self:center;">Прочитано</span>' : `<button class="btn btn-outline btn-sm" data-read-notif="${n.id}">Прочитать</button>`}
                </div>
              </div>
              <div class="meta-line" style="margin-top:4px;">${escapeHtml(n.message)}</div>
            </div>
          `).join('')}
        </div>
      `);

    const readAllBtn = body.querySelector('#notif-read-all-btn');
    if (readAllBtn) {
      readAllBtn.addEventListener('click', onReadAllNotifs);
    }

    body.querySelectorAll('[data-goto-notif]').forEach(btn => {
      btn.addEventListener('click', () => onGotoNotif(Number(btn.dataset.gotoNotif)));
    });

    body.querySelectorAll('[data-read-notif]').forEach(btn => {
      btn.addEventListener('click', () => onReadNotif(Number(btn.dataset.readNotif)));
    });
  }
}