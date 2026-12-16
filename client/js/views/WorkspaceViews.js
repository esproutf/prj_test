import { escapeHtml, formatBytes, formatDate, formatDateTime, formatMoney, roleTitle, statusLabel } from './ComponentsView.js';

/**
 * Рендереры всех рабочих представлений (слой View в клиентском MVC).
 */
export function renderWorkspaceView(state) {
  switch (state.activeView) {
    case 'dashboard': return renderDashboard(state);
    case 'tenants': return renderTenants(state);
    case 'premises': return renderPremises(state);
    case 'contracts': return renderContracts(state);
    case 'documents': return renderDocuments(state);
    case 'billing': return renderBilling(state);
    case 'tickets': return renderTickets(state);
    case 'reports': return renderReports();
    case 'users': return renderUsers(state);
    case 'directories': return renderDirectories(state);
    case 'audit': return renderAuditLogs(state);
    case 'backup': return renderBackupRestore();
    default: return renderDashboard(state);
  }
}

function renderDashboard(state) {
  const s = state.summary || {};
  const isTenant = state.user?.role === 'TENANT';
  const expiring = s.expiringContracts || [];

  const kpis = isTenant
    ? `
      <div class="kpi-grid">
        <div class="surface-card">
          <div class="kpi-label">Активные договоры</div>
          <div class="kpi-value">${s.activeContractsCount ?? 0}</div>
          <div class="kpi-sub">Действующие аренды</div>
        </div>
        <div class="surface-card">
          <div class="kpi-label">Документы в хранилище</div>
          <div class="kpi-value">${s.totalDocumentsCount ?? 0}</div>
          <div class="kpi-sub">Договоры, акты, счета</div>
        </div>
        <div class="surface-card">
          <div class="kpi-label">Текущая задолженность</div>
          <div class="kpi-value">${formatMoney(s.totalDebtAmount)}</div>
          <div class="kpi-sub">Остаток к оплате</div>
        </div>
        <div class="surface-card">
          <div class="kpi-label">Открытые обращения</div>
          <div class="kpi-value">${s.openTicketsCount ?? 0}</div>
          <div class="kpi-sub">В работе администрации</div>
        </div>
      </div>
    `
    : `
      <div class="kpi-grid">
        <div class="surface-card">
          <div class="kpi-label">Арендаторы</div>
          <div class="kpi-value">${s.activeTenantsCount ?? 0}</div>
          <div class="kpi-sub">Активных организаций</div>
        </div>
        <div class="surface-card">
          <div class="kpi-label">Занятость помещений</div>
          <div class="kpi-value">${s.occupiedPremisesCount ?? 0} / ${s.totalPremisesCount ?? 0}</div>
          <div class="kpi-sub">Свободно: ${s.freePremisesCount ?? 0}</div>
        </div>
        <div class="surface-card">
          <div class="kpi-label">Задолженность по аренде</div>
          <div class="kpi-value">${formatMoney(s.totalDebtAmount)}</div>
          <div class="kpi-sub">Действующих договоров: ${s.activeContractsCount ?? 0}</div>
        </div>
        <div class="surface-card">
          <div class="kpi-label">Документы и заявки</div>
          <div class="kpi-value">${s.totalDocumentsCount ?? 0}</div>
          <div class="kpi-sub">Активных заявок: ${s.openTicketsCount ?? 0}</div>
        </div>
      </div>
    `;

  const expiringRows = expiring.length === 0
    ? '<div class="empty-state">Договоры с истекающим в ближайшие 45 дней сроком отсутствуют.</div>'
    : `<table>
        <thead>
          <tr><th>Номер</th><th>Арендатор</th><th>Помещение</th><th>Окончание</th><th class="num-col">Аренда/мес</th></tr>
        </thead>
        <tbody>
          ${expiring.map(c => `
            <tr>
              <td class="mono">${escapeHtml(c.contractNumber)}</td>
              <td>${escapeHtml(c.tenantName)}</td>
              <td>№${escapeHtml(c.premiseNumber)} (${c.premiseFloor} эт.)</td>
              <td class="mono">${escapeHtml(c.endDate)}</td>
              <td class="num-col">${formatMoney(c.monthlyRent)}</td>
            </tr>
          `).join('')}
        </tbody>
      </table>`;

  return `
    ${kpis}
    <div class="surface-card" style="padding:0; overflow:hidden;">
      <div style="padding:16px 20px; border-bottom:1px solid var(--border-hairline);">
        <h3 style="margin:0; font-family:var(--font-display); font-size:15px;">Договоры, срок действия которых истекает в ближайшее время</h3>
      </div>
      ${expiringRows}
    </div>
  `;
}

function renderTenants(state) {
  const categories = [...new Set(
    state.directories
      .filter(d => d.dirType === 'BUSINESS_CATEGORY' && d.active !== false)
      .map(d => d.name)
  )];
  return `
    <div class="toolbar">
      <div class="filter-group">
        <input id="filter-tenant-search" type="search" placeholder="Поиск по названию, ИНН, контакту..." value="${escapeHtml(state.filters.tenantSearch)}" style="min-width:240px;" />
        <select id="filter-tenant-category">
          <option value="ALL">Все категории</option>
          ${categories.map(cat => `<option value="${escapeHtml(cat)}" ${state.filters.tenantCategory === cat ? 'selected' : ''}>${escapeHtml(cat)}</option>`).join('')}
        </select>
        <select id="filter-tenant-status">
          <option value="ALL" ${state.filters.tenantStatus === 'ALL' ? 'selected' : ''}>Все статусы</option>
          <option value="ACTIVE" ${state.filters.tenantStatus === 'ACTIVE' ? 'selected' : ''}>Активные</option>
          <option value="ARCHIVED" ${state.filters.tenantStatus === 'ARCHIVED' ? 'selected' : ''}>В архиве</option>
        </select>
      </div>
      <div class="meta-line">Найдено записей: ${state.tenants.length}</div>
    </div>

    <div class="table-wrap">
      ${state.tenants.length === 0 ? '<div class="empty-state">Арендаторы не найдены</div>' : `
        <table>
          <thead>
            <tr>
              <th>Организация</th>
              <th>ИНН / КПП</th>
              <th>Контактное лицо</th>
              <th>Телефон · E-mail</th>
              <th>Категория</th>
              <th>Статус</th>
              <th>Действия</th>
            </tr>
          </thead>
          <tbody>
            ${state.tenants.map(t => {
              const st = statusLabel(t.status);
              return `
                <tr>
                  <td><strong>${escapeHtml(t.organizationName)}</strong></td>
                  <td class="mono">${escapeHtml(t.inn)}${t.kpp ? ' / ' + escapeHtml(t.kpp) : ''}</td>
                  <td>${escapeHtml(t.contactPerson)}</td>
                  <td>${escapeHtml(t.phone)} · ${escapeHtml(t.email)}</td>
                  <td>${escapeHtml(t.businessCategory)}</td>
                  <td><span class="status-text ${st.cls}">${st.text}</span></td>
                  <td>
                    <div style="display:flex; gap:6px;">
                      <button class="btn btn-outline btn-sm" data-action="edit-tenant" data-id="${t.id}">Изменить</button>
                      <button class="btn btn-outline btn-sm" data-action="delete-tenant" data-id="${t.id}">Удалить</button>
                    </div>
                  </td>
                </tr>
              `;
            }).join('')}
          </tbody>
        </table>
      `}
    </div>
  `;
}

function renderPremises(state) {
  const floors = [...new Set([1, 2, 3, ...state.premises.map(p => Number(p.floor)).filter(n => Number.isFinite(n) && n > 0)])]
    .sort((a, b) => a - b);
  const activeFloor = floors.includes(Number(state.selectedFloor)) ? Number(state.selectedFloor) : floors[0];
  const floorItems = state.premises.filter(p => Number(p.floor) === activeFloor);
  const canManage = state.user?.role !== 'TENANT';

  const body = state.premiseDisplayMode === 'floor'
    ? `
      <div class="toolbar">
        <div class="segmented">
          ${floors.map(fl => `<button type="button" data-action="select-floor" data-floor="${fl}" class="${activeFloor === fl ? 'active' : ''}">${fl} этаж</button>`).join('')}
        </div>
        <div class="meta-line">Помещений на этаже: ${floorItems.length}</div>
      </div>
      ${floorItems.length === 0
        ? '<div class="surface-card empty-state">На этом этаже помещения по выбранному фильтру отсутствуют.</div>'
        : `
          <div class="floor-grid">
            ${floorItems.map(p => {
              const st = statusLabel(p.status);
              return `
                <div class="premise-tile">
                  <div class="premise-tile-head">
                    <span class="premise-num">№${escapeHtml(p.roomNumber)}</span>
                    <span class="status-text ${st.cls}">${st.text}</span>
                  </div>
                  <div class="meta-line">${escapeHtml(p.purpose)} · ${Number(p.areaSqm).toFixed(1)} м²</div>
                  <div class="mono" style="font-size:13px; font-weight:600;">${formatMoney(p.monthlyRate)} / мес</div>
                  ${canManage ? `<button class="btn btn-outline btn-sm" data-action="edit-premise" data-id="${p.id}">Параметры</button>` : ''}
                </div>
              `;
            }).join('')}
          </div>
        `}
    `
    : `
      <div class="table-wrap">
        ${state.premises.length === 0 ? '<div class="empty-state">Помещения по выбранному фильтру не найдены</div>' : `
          <table>
            <thead>
              <tr>
                <th>Номер</th>
                <th>Этаж</th>
                <th class="num-col">Площадь, м²</th>
                <th>Назначение</th>
                <th class="num-col">Ставка / м²</th>
                <th class="num-col">Месячная плата</th>
                <th>Статус</th>
                ${canManage ? '<th>Действия</th>' : ''}
              </tr>
            </thead>
            <tbody>
              ${state.premises.map(p => {
                const st = statusLabel(p.status);
                return `
                  <tr>
                    <td class="mono"><strong>${escapeHtml(p.roomNumber)}</strong></td>
                    <td class="tabular">${p.floor}</td>
                    <td class="num-col">${Number(p.areaSqm).toFixed(2)}</td>
                    <td>${escapeHtml(p.purpose)}</td>
                    <td class="num-col">${formatMoney(p.baseRatePerSqm)}</td>
                    <td class="num-col">${formatMoney(p.monthlyRate)}</td>
                    <td><span class="status-text ${st.cls}">${st.text}</span></td>
                    ${canManage ? `
                      <td>
                        <button class="btn btn-outline btn-sm" data-action="edit-premise" data-id="${p.id}">Изменить</button>
                      </td>
                    ` : ''}
                  </tr>
                `;
              }).join('')}
            </tbody>
          </table>
        `}
      </div>
    `;

  return `
    <div class="toolbar">
      <div class="segmented">
        <button type="button" data-action="premise-mode" data-mode="table" class="${state.premiseDisplayMode === 'table' ? 'active' : ''}">Реестр (таблица)</button>
        <button type="button" data-action="premise-mode" data-mode="floor" class="${state.premiseDisplayMode === 'floor' ? 'active' : ''}">Занятость по этажам</button>
      </div>
      <div class="filter-group">
        <select id="filter-premise-status">
          <option value="ALL" ${state.filters.premiseStatus === 'ALL' ? 'selected' : ''}>Все статусы</option>
          <option value="FREE" ${state.filters.premiseStatus === 'FREE' ? 'selected' : ''}>Свободно</option>
          <option value="OCCUPIED" ${state.filters.premiseStatus === 'OCCUPIED' ? 'selected' : ''}>Занято</option>
          <option value="MAINTENANCE" ${state.filters.premiseStatus === 'MAINTENANCE' ? 'selected' : ''}>На ремонте</option>
        </select>
      </div>
    </div>
    ${body}
  `;
}

function renderContracts(state) {
  const canManage = state.user?.role !== 'TENANT';
  return `
    <div class="toolbar">
      <div class="filter-group">
        <select id="filter-contract-status">
          <option value="ALL" ${state.filters.contractStatus === 'ALL' ? 'selected' : ''}>Все договоры</option>
          <option value="ACTIVE" ${state.filters.contractStatus === 'ACTIVE' ? 'selected' : ''}>Действующие</option>
          <option value="DRAFT" ${state.filters.contractStatus === 'DRAFT' ? 'selected' : ''}>Черновики</option>
          <option value="EXPIRED" ${state.filters.contractStatus === 'EXPIRED' ? 'selected' : ''}>Истёкшие</option>
          <option value="TERMINATED" ${state.filters.contractStatus === 'TERMINATED' ? 'selected' : ''}>Расторгнутые</option>
        </select>
      </div>
    </div>

    <div class="table-wrap">
      ${state.contracts.length === 0 ? '<div class="empty-state">Договоры аренды не найдены</div>' : `
        <table>
          <thead>
            <tr>
              <th>Номер договора</th>
              <th>Арендатор</th>
              <th>Помещение</th>
              <th>Период действия</th>
              <th class="num-col">Арендная плата</th>
              <th>Порядок расчётов</th>
              <th>Статус</th>
              ${canManage ? '<th>Действия</th>' : ''}
            </tr>
          </thead>
          <tbody>
            ${state.contracts.map(c => {
              const st = statusLabel(c.status);
              return `
                <tr>
                  <td class="mono"><strong>${escapeHtml(c.contractNumber)}</strong></td>
                  <td>${escapeHtml(c.tenantName)}</td>
                  <td>№${escapeHtml(c.premiseNumber)} (${c.premiseFloor} эт.)</td>
                  <td class="mono">${escapeHtml(c.startDate)} — ${escapeHtml(c.endDate)}</td>
                  <td class="num-col">${formatMoney(c.monthlyRent)}</td>
                  <td>${escapeHtml(c.paymentTerms)}</td>
                  <td><span class="status-text ${st.cls}">${st.text}</span></td>
                  ${canManage ? `
                    <td>
                      <div style="display:flex; gap:6px;">
                        <button class="btn btn-outline btn-sm" data-action="edit-contract" data-id="${c.id}">Продлить / Изменить</button>
                        ${c.status === 'ACTIVE' ? `<button class="btn btn-outline btn-sm" data-action="terminate-contract" data-id="${c.id}">Расторгнуть</button>` : ''}
                        <button class="btn btn-outline btn-sm" data-action="delete-contract" data-id="${c.id}">Удалить</button>
                      </div>
                    </td>
                  ` : ''}
                </tr>
              `;
            }).join('')}
          </tbody>
        </table>
      `}
    </div>
  `;
}

function renderDocuments(state) {
  const isTenant = state.user?.role === 'TENANT';
  const docTypes = state.directories.filter(d => d.dirType === 'DOCUMENT_TYPE' && d.active !== false);
  return `
    <div class="toolbar">
      <div class="filter-group">
        <input id="filter-doc-search" type="search" placeholder="Название или имя файла..." value="${escapeHtml(state.filters.docSearch)}" />
        <input id="filter-doc-contract" type="text" placeholder="Номер договора..." value="${escapeHtml(state.filters.docContract)}" />
        <select id="filter-doc-type">
          <option value="ALL">Все типы документов</option>
          ${docTypes.map(d => `<option value="${escapeHtml(d.name)}" ${state.filters.docType === d.name ? 'selected' : ''}>${escapeHtml(d.name)}</option>`).join('')}
        </select>
        ${isTenant ? '' : `
          <select id="filter-doc-tenant">
            <option value="">Все арендаторы</option>
            ${state.tenants.map(t => `<option value="${t.id}" ${String(state.filters.docTenantId) === String(t.id) ? 'selected' : ''}>${escapeHtml(t.organizationName)}</option>`).join('')}
          </select>
        `}
        <input id="filter-doc-from" type="date" title="Дата загрузки с" value="${escapeHtml(state.filters.docDateFrom)}" />
        <input id="filter-doc-to" type="date" title="Дата загрузки по" value="${escapeHtml(state.filters.docDateTo)}" />
      </div>
    </div>

    <div class="table-wrap">
      ${state.documents.length === 0 ? '<div class="empty-state">Документы в хранилище отсутствуют.</div>' : `
        <table>
          <thead>
            <tr>
              <th>Документ</th>
              <th>Тип</th>
              <th>Арендатор · Договор</th>
              <th>Файл и размер</th>
              <th>Версия</th>
              <th>Загружен</th>
              <th>Действия</th>
            </tr>
          </thead>
          <tbody>
            ${state.documents.map(d => {
              const canUploadNewVersion = !isTenant || Number(d.uploadedBy) === Number(state.user?.id);
              return `
                <tr>
                  <td><strong>${escapeHtml(d.title)}</strong></td>
                  <td>${escapeHtml(d.docType)}</td>
                  <td>${escapeHtml(d.tenantName)}${d.contractNumber ? ' · <span class="mono">' + escapeHtml(d.contractNumber) + '</span>' : ''}</td>
                  <td>${escapeHtml(d.fileName)} · <span class="mono">${formatBytes(d.fileSize)}</span></td>
                  <td class="mono">v${d.currentVersion}</td>
                  <td class="mono">${formatDate(d.uploadedAt)}</td>
                  <td>
                    <div style="display:flex; gap:6px;">
                      <button class="btn btn-outline btn-sm" data-action="download-doc" data-id="${d.id}">Скачать</button>
                      <button class="btn btn-outline btn-sm" data-action="versions-doc" data-id="${d.id}">Версии</button>
                      ${canUploadNewVersion ? `<button class="btn btn-outline btn-sm" data-action="new-version-doc" data-id="${d.id}">Новая версия</button>` : ''}
                    </div>
                  </td>
                </tr>
              `;
            }).join('')}
          </tbody>
        </table>
      `}
    </div>
  `;
}

function renderBilling(state) {
  const canManage = state.user?.role !== 'TENANT';
  return `
    <div class="toolbar">
      <div class="filter-group">
        <select id="filter-charge-status">
          <option value="ALL" ${state.filters.chargeStatus === 'ALL' ? 'selected' : ''}>Все статусы</option>
          <option value="UNPAID" ${state.filters.chargeStatus === 'UNPAID' ? 'selected' : ''}>Не оплачен</option>
          <option value="PARTIAL" ${state.filters.chargeStatus === 'PARTIAL' ? 'selected' : ''}>Частично оплачен</option>
          <option value="OVERDUE" ${state.filters.chargeStatus === 'OVERDUE' ? 'selected' : ''}>Просрочен</option>
          <option value="PAID" ${state.filters.chargeStatus === 'PAID' ? 'selected' : ''}>Оплачен</option>
        </select>
        <label style="display:flex; align-items:center; gap:6px; font-size:13px;">
          <input id="filter-only-debtors" type="checkbox" ${state.filters.onlyDebtors ? 'checked' : ''} />
          Только с задолженностью
        </label>
      </div>
    </div>

    <div class="table-wrap">
      ${state.charges.length === 0 ? '<div class="empty-state">Начисления и платежи отсутствуют</div>' : `
        <table>
          <thead>
            <tr>
              <th>Период</th>
              <th>Договор · Арендатор</th>
              <th class="num-col">Начислено</th>
              <th class="num-col">Оплачено</th>
              <th class="num-col">Остаток долга</th>
              <th>Срок оплаты</th>
              <th>Статус</th>
              ${canManage ? '<th>Действия</th>' : ''}
            </tr>
          </thead>
          <tbody>
            ${state.charges.map(cp => {
              const st = statusLabel(cp.status);
              return `
                <tr>
                  <td class="mono">${escapeHtml(cp.period)}</td>
                  <td><span class="mono">${escapeHtml(cp.contractNumber)}</span> · ${escapeHtml(cp.tenantName)}</td>
                  <td class="num-col">${formatMoney(cp.chargeAmount)}</td>
                  <td class="num-col">${formatMoney(cp.paidAmount)}</td>
                  <td class="num-col"><strong>${formatMoney(cp.debtAmount)}</strong></td>
                  <td class="mono">${escapeHtml(cp.dueDate)}</td>
                  <td><span class="status-text ${st.cls}">${st.text}</span></td>
                  ${canManage ? `
                    <td>
                      ${cp.debtAmount > 0 ? `<button class="btn btn-outline btn-sm" data-action="record-payment" data-id="${cp.id}">Внести платёж</button>` : '<span class="meta-line">Погашен</span>'}
                    </td>
                  ` : ''}
                </tr>
              `;
            }).join('')}
          </tbody>
        </table>
      `}
    </div>
  `;
}

function renderTickets(state) {
  const canManage = state.user?.role !== 'TENANT';
  return `
    <div class="toolbar">
      <div class="filter-group">
        <select id="filter-ticket-status">
          <option value="ALL" ${state.filters.ticketStatus === 'ALL' ? 'selected' : ''}>Все статусы</option>
          <option value="OPEN" ${state.filters.ticketStatus === 'OPEN' ? 'selected' : ''}>Открытые</option>
          <option value="IN_PROGRESS" ${state.filters.ticketStatus === 'IN_PROGRESS' ? 'selected' : ''}>В работе</option>
          <option value="RESOLVED" ${state.filters.ticketStatus === 'RESOLVED' ? 'selected' : ''}>Решённые</option>
          <option value="CLOSED" ${state.filters.ticketStatus === 'CLOSED' ? 'selected' : ''}>Закрытые</option>
        </select>
      </div>
    </div>

    <div class="table-wrap">
      ${state.tickets.length === 0 ? '<div class="empty-state">Обращения отсутствуют</div>' : `
        <table>
          <thead>
            <tr>
              <th>#</th>
              <th>Тема обращения</th>
              <th>Арендатор</th>
              <th>Приоритет</th>
              <th>Статус</th>
              <th>Комментарии</th>
              <th>Действия</th>
            </tr>
          </thead>
          <tbody>
            ${state.tickets.map(tk => {
              const st = statusLabel(tk.status);
              const pr = statusLabel(tk.priority);
              return `
                <tr>
                  <td class="mono">#${tk.id}</td>
                  <td><strong>${escapeHtml(tk.subject)}</strong></td>
                  <td>${escapeHtml(tk.tenantName)}</td>
                  <td><span class="status-text ${pr.cls}">${pr.text}</span></td>
                  <td><span class="status-text ${st.cls}">${st.text}</span></td>
                  <td class="tabular">${(tk.comments || []).length}</td>
                  <td>
                    <div style="display:flex; gap:6px;">
                      <button class="btn btn-outline btn-sm" data-action="open-ticket" data-id="${tk.id}">Открыть</button>
                      ${canManage ? `<button class="btn btn-outline btn-sm" data-action="edit-ticket-status" data-id="${tk.id}">Статус</button>` : ''}
                      <button class="btn btn-outline btn-sm" data-action="delete-ticket" data-id="${tk.id}">Удалить</button>
                    </div>
                  </td>
                </tr>
              `;
            }).join('')}
          </tbody>
        </table>
      `}
    </div>
  `;
}

function renderReports() {
  return `
    <div class="kpi-grid grid-3">
      <div class="surface-card">
        <h3 style="margin:0 0 8px 0; font-family:var(--font-display); font-size:16px;">Занятость помещений</h3>
        <p class="meta-line" style="margin:0 0 16px 0;">Полный реестр площадей ТРЦ с этажами, ставками и текущим статусом занятости.</p>
        <button class="btn btn-primary btn-sm" data-action="export-csv" data-report="OCCUPANCY">Экспорт в CSV</button>
      </div>
      <div class="surface-card">
        <h3 style="margin:0 0 8px 0; font-family:var(--font-display); font-size:16px;">Список договоров</h3>
        <p class="meta-line" style="margin:0 0 16px 0;">Реестр договоров аренды со сроками действия, суммами и статусами.</p>
        <button class="btn btn-primary btn-sm" data-action="export-csv" data-report="CONTRACTS">Экспорт в CSV</button>
      </div>
      <div class="surface-card">
        <h3 style="margin:0 0 8px 0; font-family:var(--font-display); font-size:16px;">Задолженность арендаторов</h3>
        <p class="meta-line" style="margin:0 0 16px 0;">Сводка начислений, поступивших платежей и остатка задолженности по организациям.</p>
        <button class="btn btn-primary btn-sm" data-action="export-csv" data-report="DEBT">Экспорт в CSV</button>
      </div>
    </div>
  `;
}

function renderUsers(state) {
  const currentUserId = state.user?.id;
  return `
    <div class="table-wrap">
      ${state.users.length === 0 ? '<div class="empty-state">Пользователи не найдены</div>' : `
        <table>
          <thead>
            <tr>
              <th>Логин</th>
              <th>ФИО</th>
              <th>Роль</th>
              <th>Статус</th>
              <th>Действия</th>
            </tr>
          </thead>
          <tbody>
            ${state.users.map(u => `
              <tr>
                <td class="mono"><strong>${escapeHtml(u.login)}</strong></td>
                <td>${escapeHtml(u.fullName)}</td>
                <td>${escapeHtml(roleTitle(u.role))}</td>
                <td>
                  <span class="status-text ${u.blocked ? 'status-danger' : 'status-ok'}">
                    ${u.blocked ? 'Заблокирован' : 'Активен'}
                  </span>
                </td>
                <td>
                  <div style="display:flex; gap:6px;">
                    <button class="btn btn-outline btn-sm" data-action="edit-user" data-id="${u.id}">Изменить</button>
                    ${u.id === currentUserId
                      ? '<span class="meta-line" style="align-self:center;">Текущая сессия</span>'
                      : `
                        <button class="btn btn-outline btn-sm" data-action="toggle-block-user" data-id="${u.id}">
                          ${u.blocked ? 'Разблокировать' : 'Заблокировать'}
                        </button>
                        <button class="btn btn-outline btn-sm" data-action="delete-user" data-id="${u.id}">Удалить</button>
                      `}
                  </div>
                </td>
              </tr>
            `).join('')}
          </tbody>
        </table>
      `}
    </div>
  `;
}

function renderDirectories(state) {
  return `
    <div class="table-wrap">
      ${state.directories.length === 0 ? '<div class="empty-state">Записи справочников отсутствуют</div>' : `
        <table>
          <thead>
            <tr>
              <th>Справочник</th>
              <th>Код</th>
              <th>Наименование</th>
              <th>Описание</th>
              <th>Статус</th>
              <th>Действия</th>
            </tr>
          </thead>
          <tbody>
            ${state.directories.map(d => `
              <tr>
                <td class="mono">${escapeHtml(d.dirType)}</td>
                <td class="mono">${escapeHtml(d.code)}</td>
                <td><strong>${escapeHtml(d.name)}</strong></td>
                <td>${escapeHtml(d.description)}</td>
                <td><span class="status-text ${d.active ? 'status-ok' : 'status-muted'}">${d.active ? 'Активен' : 'Отключён'}</span></td>
                <td>
                  <div style="display:flex; gap:6px;">
                    <button class="btn btn-outline btn-sm" data-action="edit-directory" data-id="${d.id}">Изменить</button>
                    <button class="btn btn-outline btn-sm" data-action="delete-directory" data-id="${d.id}">Удалить</button>
                  </div>
                </td>
              </tr>
            `).join('')}
          </tbody>
        </table>
      `}
    </div>
  `;
}

function renderAuditLogs(state) {
  return `
    <div class="toolbar">
      <div class="filter-group">
        <input id="filter-audit-user" type="text" placeholder="Логин пользователя..." value="${escapeHtml(state.filters.auditUser)}" />
        <input id="filter-audit-action" type="text" placeholder="Действие (LOGIN, CREATE...)..." value="${escapeHtml(state.filters.auditAction)}" />
        <input id="filter-audit-from" type="date" title="Дата с" value="${escapeHtml(state.filters.auditDateFrom)}" />
        <input id="filter-audit-to" type="date" title="Дата по" value="${escapeHtml(state.filters.auditDateTo)}" />
        <button id="apply-audit-filter-btn" class="btn btn-outline btn-sm" type="button">Применить фильтр</button>
      </div>
    </div>
    <div class="table-wrap">
      ${state.auditLogs.length === 0 ? '<div class="empty-state">Записи журнала действий не найдены</div>' : `
        <table>
          <thead>
            <tr>
              <th>Время</th>
              <th>Пользователь</th>
              <th>Роль</th>
              <th>Действие</th>
              <th>Сущность</th>
              <th>Подробности</th>
              <th>IP-адрес</th>
            </tr>
          </thead>
          <tbody>
            ${state.auditLogs.map(a => `
              <tr>
                <td class="mono">${escapeHtml(formatDateTime(a.createdAt))}</td>
                <td class="mono">${escapeHtml(a.userLogin)}</td>
                <td>${escapeHtml(a.userRole)}</td>
                <td class="mono">${escapeHtml(a.action)}</td>
                <td>${escapeHtml(a.entityType)}${a.entityId ? ' #' + a.entityId : ''}</td>
                <td>${escapeHtml(a.details)}</td>
                <td class="mono">${escapeHtml(a.ipAddress || '—')}</td>
              </tr>
            `).join('')}
          </tbody>
        </table>
      `}
    </div>
  `;
}

function renderBackupRestore() {
  return `
    <div class="kpi-grid grid-2">
      <div class="surface-card">
        <h3 style="margin:0 0 8px 0; font-family:var(--font-display); font-size:16px;">Резервное копирование</h3>
        <p class="meta-line" style="margin:0 0 16px 0;">Выгрузка полного снимка справочников, пользователей, арендаторов, помещений, договоров, документов, расчётов и обращений в JSON-файл.</p>
        <button class="btn btn-primary btn-sm" data-action="create-backup">Создать и скачать копию</button>
      </div>
      <div class="surface-card">
        <h3 style="margin:0 0 8px 0; font-family:var(--font-display); font-size:16px;">Восстановление данных</h3>
        <p class="meta-line" style="margin:0 0 12px 0;">Выберите JSON-файл резервной копии для восстановления записей на сервере.</p>
        <input id="backup-file-input" type="file" accept=".json,application/json" style="margin-bottom:12px;" />
        <button class="btn btn-outline btn-sm" data-action="restore-backup">Восстановить из файла</button>
      </div>
    </div>
  `;
}
