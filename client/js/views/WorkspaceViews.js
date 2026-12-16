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
    case 'reports': return renderReports(state);
    case 'users': return renderUsers(state);
    case 'directories': return renderDirectories(state);
    case 'audit': return renderAuditLogs(state);
    case 'backup': return renderBackupRestore(state);
    default: return renderDashboard(state);
  }
}

function renderDashboard(state) {
  const s = state.summary || {};
  const isTenant = state.user?.role === 'TENANT';
  const expiring = s.expiringContracts || [];
  const tenantPremises = s.tenantPremises || [];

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

  const tenantPremisesCard = isTenant ? `
    <div class="surface-card" style="padding:0; overflow:hidden; margin-bottom:20px;">
      <div style="padding:16px 20px; border-bottom:1px solid var(--border-hairline);">
        <h3 style="margin:0; font-family:var(--font-display); font-size:15px;">Арендуемые помещения</h3>
      </div>
      ${tenantPremises.length === 0
        ? '<div class="empty-state">У вас пока нет действующих договоров аренды помещений.</div>'
        : `<table>
            <thead>
              <tr><th>Помещение</th><th>Этаж</th><th class="num-col">Площадь, м²</th><th>Назначение</th><th>Договор</th><th>Окончание</th><th class="num-col">Аренда/мес</th></tr>
            </thead>
            <tbody>
              ${tenantPremises.map(tp => `
                <tr>
                  <td class="mono"><strong>№${escapeHtml(tp.roomNumber)}</strong></td>
                  <td class="tabular">${tp.floor}</td>
                  <td class="num-col">${Number(tp.areaSqm || 0).toFixed(2)}</td>
                  <td>${escapeHtml(tp.purpose)}</td>
                  <td class="mono">${escapeHtml(tp.contractNumber)}</td>
                  <td class="mono">${escapeHtml(tp.endDate)}</td>
                  <td class="num-col">${formatMoney(tp.monthlyRent)}</td>
                </tr>
              `).join('')}
            </tbody>
          </table>`}
    </div>
  ` : '';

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
    ${tenantPremisesCard}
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
                      <button class="btn btn-outline btn-sm" data-action="profile-tenant" data-id="${t.id}">Профиль</button>
                      <button class="btn btn-outline btn-sm" data-action="edit-tenant" data-id="${t.id}">Изменить</button>
                      ${t.status === 'ARCHIVED' ? '' : `<button class="btn btn-outline btn-sm" data-action="delete-tenant" data-id="${t.id}">Удалить</button>`}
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

  const activeContractByPremise = new Map();
  for (const c of state.contracts || []) {
    if (c.status === 'ACTIVE') {
      activeContractByPremise.set(Number(c.premiseId), c);
    }
  }

  const tablePremises = state.filters.premiseFloor === 'ALL'
    ? state.premises
    : state.premises.filter(p => String(p.floor) === String(state.filters.premiseFloor));

  const occupiedCount = floorItems.filter(p => p.status === 'OCCUPIED').length;
  const freeCount = floorItems.filter(p => p.status === 'FREE').length;
  const totalFloorArea = floorItems.reduce((sum, p) => sum + Number(p.areaSqm || 0), 0);

  const body = state.premiseDisplayMode === 'floor'
    ? `
      <div class="toolbar">
        <div class="segmented">
          ${floors.map(fl => `<button type="button" data-action="select-floor" data-floor="${fl}" class="${activeFloor === fl ? 'active' : ''}">${fl} этаж</button>`).join('')}
        </div>
        <div class="meta-line">
          Всего: <strong>${floorItems.length}</strong> · Занято: <strong>${occupiedCount}</strong> · Свободно: <strong>${freeCount}</strong> · Площадь: <strong>${totalFloorArea.toFixed(1)} м²</strong>
        </div>
      </div>
      ${floorItems.length === 0
        ? '<div class="surface-card empty-state">На этом этаже помещения по выбранному фильтру отсутствуют.</div>'
        : `
          <div class="floor-grid">
            ${floorItems.map(p => {
              const st = statusLabel(p.status);
              const contract = activeContractByPremise.get(Number(p.id));
              return `
                <div class="premise-tile">
                  <div class="premise-tile-head">
                    <span class="premise-num">№${escapeHtml(p.roomNumber)}</span>
                    <span class="status-text ${st.cls}">${st.text}</span>
                  </div>
                  <div class="meta-line">${escapeHtml(p.purpose)} · ${Number(p.areaSqm).toFixed(1)} м²</div>
                  <div class="mono" style="font-size:13px; font-weight:600;">${formatMoney(p.monthlyRate)} / мес</div>
                  ${contract ? `
                    <div class="meta-line" style="padding-top:4px; border-top:1px solid var(--border-hairline);">
                      <div><strong>${escapeHtml(contract.tenantName)}</strong></div>
                      <div class="mono">${escapeHtml(contract.contractNumber)} · до ${escapeHtml(contract.endDate)}</div>
                    </div>
                  ` : ''}
                  ${canManage ? `<button class="btn btn-outline btn-sm" data-action="edit-premise" data-id="${p.id}">Параметры</button>` : ''}
                </div>
              `;
            }).join('')}
          </div>
        `}
    `
    : `
      <div class="table-wrap">
        ${tablePremises.length === 0 ? '<div class="empty-state">Помещения по выбранному фильтру не найдены</div>' : `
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
                ${canManage ? '<th>Арендатор / Договор</th><th>Действия</th>' : ''}
              </tr>
            </thead>
            <tbody>
              ${tablePremises.map(p => {
                const st = statusLabel(p.status);
                const contract = activeContractByPremise.get(Number(p.id));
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
                      <td>${contract ? `${escapeHtml(contract.tenantName)} <span class="mono meta-line">(${escapeHtml(contract.contractNumber)})</span>` : '<span class="meta-line">—</span>'}</td>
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
        ${state.premiseDisplayMode === 'table' ? `
          <select id="filter-premise-floor">
            <option value="ALL" ${state.filters.premiseFloor === 'ALL' ? 'selected' : ''}>Все этажи</option>
            ${floors.map(fl => `<option value="${fl}" ${String(state.filters.premiseFloor) === String(fl) ? 'selected' : ''}>${fl} этаж</option>`).join('')}
          </select>
        ` : ''}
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
        <input id="filter-contract-search" type="search" placeholder="Поиск по номеру, арендатору, помещению..." value="${escapeHtml(state.filters.contractSearch)}" style="min-width:250px;" />
        <select id="filter-contract-status">
          <option value="ALL" ${state.filters.contractStatus === 'ALL' ? 'selected' : ''}>Все договоры</option>
          <option value="ACTIVE" ${state.filters.contractStatus === 'ACTIVE' ? 'selected' : ''}>Действующие</option>
          <option value="DRAFT" ${state.filters.contractStatus === 'DRAFT' ? 'selected' : ''}>Черновики</option>
          <option value="EXPIRED" ${state.filters.contractStatus === 'EXPIRED' ? 'selected' : ''}>Истёкшие</option>
          <option value="TERMINATED" ${state.filters.contractStatus === 'TERMINATED' ? 'selected' : ''}>Расторгнутые</option>
        </select>
      </div>
      <div class="meta-line">Найдено договоров: ${state.contracts.length}</div>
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
                      <div style="display:flex; flex-wrap:wrap; gap:6px;">
                        ${c.status === 'ACTIVE' || c.status === 'EXPIRED' ? `<button class="btn btn-outline btn-sm" data-action="renew-contract" data-id="${c.id}">Продлить</button>` : ''}
                        <button class="btn btn-outline btn-sm" data-action="edit-contract" data-id="${c.id}">Изменить</button>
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

function isPreviewableDoc(doc) {
  const name = (doc.fileName || '').toLowerCase();
  const mime = (doc.mimeType || '').toLowerCase();
  return mime.startsWith('image/')
    || mime === 'application/pdf'
    || mime.startsWith('text/')
    || mime === 'application/json'
    || /\.(pdf|png|jpe?g|gif|webp|svg|txt|csv|json|xml|log)$/.test(name);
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
              const canEditOrDelete = !isTenant || Number(d.uploadedBy) === Number(state.user?.id);
              const previewable = isPreviewableDoc(d);
              return `
                <tr>
                  <td><strong>${escapeHtml(d.title)}</strong></td>
                  <td>${escapeHtml(d.docType)}</td>
                  <td>${escapeHtml(d.tenantName)}${d.contractNumber ? ' · <span class="mono">' + escapeHtml(d.contractNumber) + '</span>' : ''}</td>
                  <td>${escapeHtml(d.fileName)} · <span class="mono">${formatBytes(d.fileSize)}</span></td>
                  <td class="mono">v${d.currentVersion}</td>
                  <td class="mono">${formatDate(d.uploadedAt)}</td>
                  <td>
                    <div style="display:flex; flex-wrap:wrap; gap:6px;">
                      ${previewable ? `<button class="btn btn-outline btn-sm" data-action="preview-doc" data-id="${d.id}">Просмотр</button>` : ''}
                      <button class="btn btn-outline btn-sm" data-action="download-doc" data-id="${d.id}">Скачать</button>
                      <button class="btn btn-outline btn-sm" data-action="versions-doc" data-id="${d.id}">Версии</button>
                      ${canEditOrDelete ? `
                        <button class="btn btn-outline btn-sm" data-action="new-version-doc" data-id="${d.id}">Новая версия</button>
                        <button class="btn btn-outline btn-sm" data-action="edit-doc-meta" data-id="${d.id}">Изменить</button>
                        <button class="btn btn-outline btn-sm" data-action="delete-doc" data-id="${d.id}">Удалить</button>
                      ` : ''}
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
  const totalCharged = state.charges.reduce((sum, cp) => sum + Number(cp.chargeAmount || 0), 0);
  const totalPaid = state.charges.reduce((sum, cp) => sum + Number(cp.paidAmount || 0), 0);
  const totalDebt = state.charges.reduce((sum, cp) => sum + Number(cp.debtAmount || 0), 0);

  return `
    <div class="toolbar">
      <div class="filter-group">
        <input id="filter-charge-period" type="month" title="Фильтр по периоду" value="${escapeHtml(state.filters.chargePeriod)}" />
        ${canManage ? `
          <select id="filter-charge-tenant">
            <option value="">Все арендаторы</option>
            ${state.tenants.map(t => `<option value="${t.id}" ${String(state.filters.chargeTenantId) === String(t.id) ? 'selected' : ''}>${escapeHtml(t.organizationName)}</option>`).join('')}
          </select>
        ` : ''}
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
              <th>Действия</th>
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
                  <td>
                    <div style="display:flex; flex-wrap:wrap; gap:6px;">
                      <button class="btn btn-outline btn-sm" data-action="invoice-charge" data-id="${cp.id}">Счёт</button>
                      <button class="btn btn-outline btn-sm" data-action="payment-history" data-id="${cp.id}">История</button>
                      ${canManage && cp.debtAmount > 0 ? `<button class="btn btn-primary btn-sm" data-action="record-payment" data-id="${cp.id}">Внести платёж</button>` : ''}
                    </div>
                  </td>
                </tr>
              `;
            }).join('')}
          </tbody>
          <tfoot>
            <tr>
              <td colspan="2">Итого по выборке (${state.charges.length}):</td>
              <td class="num-col">${formatMoney(totalCharged)}</td>
              <td class="num-col">${formatMoney(totalPaid)}</td>
              <td class="num-col">${formatMoney(totalDebt)}</td>
              <td colspan="3"></td>
            </tr>
          </tfoot>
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
        <select id="filter-ticket-priority">
          <option value="ALL" ${state.filters.ticketPriority === 'ALL' ? 'selected' : ''}>Все приоритеты</option>
          <option value="LOW" ${state.filters.ticketPriority === 'LOW' ? 'selected' : ''}>Низкий</option>
          <option value="MEDIUM" ${state.filters.ticketPriority === 'MEDIUM' ? 'selected' : ''}>Средний</option>
          <option value="HIGH" ${state.filters.ticketPriority === 'HIGH' ? 'selected' : ''}>Высокий</option>
          <option value="URGENT" ${state.filters.ticketPriority === 'URGENT' ? 'selected' : ''}>Срочный</option>
        </select>
      </div>
      <div class="meta-line">Найдено обращений: ${state.tickets.length}</div>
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
              <th>Ответственный</th>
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
                  <td>${escapeHtml(tk.assignedStaffName || '—')}</td>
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

function renderReportPreviewSection(preview) {
  if (!preview) return '';
  const type = preview.reportType;
  const s = preview.summary || {};
  const rows = preview.rows || [];

  if (type === 'OCCUPANCY') {
    return `
      <div class="surface-card" style="margin-top:20px;">
        <div class="toolbar" style="margin-bottom:12px;">
          <h3 style="margin:0; font-size:15px;">Предпросмотр: Занятость помещений</h3>
          <button class="btn btn-primary btn-sm" data-action="export-csv" data-report="OCCUPANCY">Скачать CSV</button>
        </div>
        <div class="meta-line" style="margin-bottom:12px;">
          Всего помещений: <strong>${s.totalCount ?? 0}</strong> · Занято: <strong>${s.occupiedCount ?? 0}</strong> · Свободно: <strong>${s.freeCount ?? 0}</strong> · На ремонте: <strong>${s.maintenanceCount ?? 0}</strong> · Занято площадей: <strong>${Number(s.occupiedAreaSqm || 0).toFixed(1)} / ${Number(s.totalAreaSqm || 0).toFixed(1)} м²</strong>
        </div>
        <div class="table-wrap">
          <table>
            <thead><tr><th>Номер</th><th>Этаж</th><th class="num-col">Площадь, м²</th><th>Назначение</th><th class="num-col">Месячная ставка</th><th>Статус</th></tr></thead>
            <tbody>
              ${rows.map(p => {
                const st = statusLabel(p.status);
                return `<tr>
                  <td class="mono">${escapeHtml(p.roomNumber)}</td>
                  <td class="tabular">${p.floor}</td>
                  <td class="num-col">${Number(p.areaSqm).toFixed(2)}</td>
                  <td>${escapeHtml(p.purpose)}</td>
                  <td class="num-col">${formatMoney(p.monthlyRate)}</td>
                  <td><span class="status-text ${st.cls}">${st.text}</span></td>
                </tr>`;
              }).join('')}
            </tbody>
          </table>
        </div>
      </div>
    `;
  }

  if (type === 'CONTRACTS') {
    return `
      <div class="surface-card" style="margin-top:20px;">
        <div class="toolbar" style="margin-bottom:12px;">
          <h3 style="margin:0; font-size:15px;">Предпросмотр: Список договоров аренды</h3>
          <button class="btn btn-primary btn-sm" data-action="export-csv" data-report="CONTRACTS">Скачать CSV</button>
        </div>
        <div class="meta-line" style="margin-bottom:12px;">
          Всего договоров: <strong>${s.totalCount ?? 0}</strong> · Действующих: <strong>${s.activeCount ?? 0}</strong> · Ежемесячный арендный поток: <strong>${formatMoney(s.activeMonthlyRent)}</strong>
        </div>
        <div class="table-wrap">
          <table>
            <thead><tr><th>Номер</th><th>Арендатор</th><th>Помещение</th><th>Срок действия</th><th class="num-col">Плата/мес</th><th>Статус</th></tr></thead>
            <tbody>
              ${rows.map(c => {
                const st = statusLabel(c.status);
                return `<tr>
                  <td class="mono">${escapeHtml(c.contractNumber)}</td>
                  <td>${escapeHtml(c.tenantName)}</td>
                  <td>№${escapeHtml(c.premiseNumber)} (${c.premiseFloor} эт.)</td>
                  <td class="mono">${escapeHtml(c.startDate)} — ${escapeHtml(c.endDate)}</td>
                  <td class="num-col">${formatMoney(c.monthlyRent)}</td>
                  <td><span class="status-text ${st.cls}">${st.text}</span></td>
                </tr>`;
              }).join('')}
            </tbody>
          </table>
        </div>
      </div>
    `;
  }

  if (type === 'DEBT') {
    return `
      <div class="surface-card" style="margin-top:20px;">
        <div class="toolbar" style="margin-bottom:12px;">
          <h3 style="margin:0; font-size:15px;">Предпросмотр: Задолженность арендаторов</h3>
          <button class="btn btn-primary btn-sm" data-action="export-csv" data-report="DEBT">Скачать CSV</button>
        </div>
        <div class="meta-line" style="margin-bottom:12px;">
          Организаций: <strong>${s.tenantsCount ?? 0}</strong> · Всего начислено: <strong>${formatMoney(s.totalCharged)}</strong> · Оплачено: <strong>${formatMoney(s.totalPaid)}</strong> · Остаток долга: <strong>${formatMoney(s.totalDebt)}</strong>
        </div>
        <div class="table-wrap">
          <table>
            <thead><tr><th>Арендатор</th><th class="num-col">Начислено</th><th class="num-col">Оплачено</th><th class="num-col">Остаток задолженности</th></tr></thead>
            <tbody>
              ${rows.map(r => `<tr>
                <td><strong>${escapeHtml(r.tenantName)}</strong></td>
                <td class="num-col">${formatMoney(r.charged)}</td>
                <td class="num-col">${formatMoney(r.paid)}</td>
                <td class="num-col"><strong>${formatMoney(r.debt)}</strong></td>
              </tr>`).join('')}
            </tbody>
          </table>
        </div>
      </div>
    `;
  }

  return '';
}

function renderReports(state) {
  return `
    <div class="kpi-grid grid-3">
      <div class="surface-card">
        <h3 style="margin:0 0 8px 0; font-family:var(--font-display); font-size:16px;">Занятость помещений</h3>
        <p class="meta-line" style="margin:0 0 16px 0;">Полный реестр площадей ТРЦ с этажами, ставками и текущим статусом занятости.</p>
        <div style="display:flex; gap:8px; flex-wrap:wrap;">
          <button class="btn btn-outline btn-sm" data-action="preview-report" data-report="OCCUPANCY">Предпросмотр</button>
          <button class="btn btn-primary btn-sm" data-action="export-csv" data-report="OCCUPANCY">Экспорт в CSV</button>
        </div>
      </div>
      <div class="surface-card">
        <h3 style="margin:0 0 8px 0; font-family:var(--font-display); font-size:16px;">Список договоров</h3>
        <p class="meta-line" style="margin:0 0 16px 0;">Реестр договоров аренды со сроками действия, суммами и статусами.</p>
        <div style="display:flex; gap:8px; flex-wrap:wrap;">
          <button class="btn btn-outline btn-sm" data-action="preview-report" data-report="CONTRACTS">Предпросмотр</button>
          <button class="btn btn-primary btn-sm" data-action="export-csv" data-report="CONTRACTS">Экспорт в CSV</button>
        </div>
      </div>
      <div class="surface-card">
        <h3 style="margin:0 0 8px 0; font-family:var(--font-display); font-size:16px;">Задолженность арендаторов</h3>
        <p class="meta-line" style="margin:0 0 16px 0;">Сводка начислений, поступивших платежей и остатка задолженности по организациям.</p>
        <div style="display:flex; gap:8px; flex-wrap:wrap;">
          <button class="btn btn-outline btn-sm" data-action="preview-report" data-report="DEBT">Предпросмотр</button>
          <button class="btn btn-primary btn-sm" data-action="export-csv" data-report="DEBT">Экспорт в CSV</button>
        </div>
      </div>
    </div>
    ${renderReportPreviewSection(state.reportPreview)}
  `;
}

function renderUsers(state) {
  const currentUserId = state.user?.id;
  return `
    <div class="toolbar">
      <div class="filter-group">
        <input id="filter-user-search" type="search" placeholder="Поиск по логину, ФИО, организации..." value="${escapeHtml(state.filters.userSearch)}" style="min-width:240px;" />
        <select id="filter-user-role">
          <option value="ALL" ${state.filters.userRole === 'ALL' ? 'selected' : ''}>Все роли</option>
          <option value="ADMIN" ${state.filters.userRole === 'ADMIN' ? 'selected' : ''}>Администратор</option>
          <option value="STAFF" ${state.filters.userRole === 'STAFF' ? 'selected' : ''}>Сотрудник ТРЦ</option>
          <option value="TENANT" ${state.filters.userRole === 'TENANT' ? 'selected' : ''}>Арендатор</option>
        </select>
      </div>
      <div class="meta-line">Найдено пользователей: ${state.users.length}</div>
    </div>

    <div class="table-wrap">
      ${state.users.length === 0 ? '<div class="empty-state">Пользователи не найдены</div>' : `
        <table>
          <thead>
            <tr>
              <th>Логин</th>
              <th>ФИО</th>
              <th>Роль</th>
              <th>Привязанная организация</th>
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
                <td>${escapeHtml(u.tenantName || '—')}</td>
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
  const source = state.filteredDirectories.length > 0 || state.filters.dirType !== 'ALL' || state.filters.dirSearch
    ? state.filteredDirectories
    : state.directories;

  return `
    <div class="toolbar">
      <div class="filter-group">
        <select id="filter-dir-type">
          <option value="ALL" ${state.filters.dirType === 'ALL' ? 'selected' : ''}>Все справочники</option>
          <option value="DOCUMENT_TYPE" ${state.filters.dirType === 'DOCUMENT_TYPE' ? 'selected' : ''}>Типы документов</option>
          <option value="PREMISE_PURPOSE" ${state.filters.dirType === 'PREMISE_PURPOSE' ? 'selected' : ''}>Назначение помещений</option>
          <option value="BUSINESS_CATEGORY" ${state.filters.dirType === 'BUSINESS_CATEGORY' ? 'selected' : ''}>Категории арендаторов</option>
        </select>
        <input id="filter-dir-search" type="search" placeholder="Поиск по коду или названию..." value="${escapeHtml(state.filters.dirSearch)}" style="min-width:220px;" />
      </div>
      <div class="meta-line">Записей: ${source.length}</div>
    </div>

    <div class="table-wrap">
      ${source.length === 0 ? '<div class="empty-state">Записи справочников отсутствуют</div>' : `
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
            ${source.map(d => `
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
      <button class="btn btn-primary btn-sm" data-action="export-audit-csv" type="button">Экспорт в CSV</button>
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

function renderBackupRestore(state) {
  const backups = state.backups || [];
  return `
    <div class="kpi-grid grid-2">
      <div class="surface-card">
        <h3 style="margin:0 0 8px 0; font-family:var(--font-display); font-size:16px;">Резервное копирование</h3>
        <p class="meta-line" style="margin:0 0 16px 0;">Выгрузка полного снимка справочников, пользователей, арендаторов, помещений, договоров, документов, расчётов, платежей и обращений в JSON-файл.</p>
        <button class="btn btn-primary btn-sm" data-action="create-backup">Создать и скачать копию</button>
      </div>
      <div class="surface-card">
        <h3 style="margin:0 0 8px 0; font-family:var(--font-display); font-size:16px;">Восстановление из локального файла</h3>
        <p class="meta-line" style="margin:0 0 12px 0;">Выберите JSON-файл резервной копии на вашем компьютере для восстановления записей.</p>
        <input id="backup-file-input" type="file" accept=".json,application/json" style="margin-bottom:12px;" />
        <button class="btn btn-outline btn-sm" data-action="restore-backup">Восстановить из файла</button>
      </div>
    </div>

    <div class="surface-card" style="padding:0; overflow:hidden;">
      <div style="padding:16px 20px; border-bottom:1px solid var(--border-hairline);">
        <h3 style="margin:0; font-family:var(--font-display); font-size:15px;">Резервные копии на сервере</h3>
      </div>
      ${backups.length === 0
        ? '<div class="empty-state">На сервере пока нет сохранённых резервных копий.</div>'
        : `<table>
            <thead>
              <tr><th>Имя файла</th><th class="num-col">Размер</th><th>Дата создания</th><th>Действия</th></tr>
            </thead>
            <tbody>
              ${backups.map(b => `
                <tr>
                  <td class="mono"><strong>${escapeHtml(b.fileName)}</strong></td>
                  <td class="num-col mono">${formatBytes(b.sizeBytes)}</td>
                  <td class="mono">${escapeHtml(formatDateTime(b.modifiedAt))}</td>
                  <td>
                    <div style="display:flex; gap:6px;">
                      <button class="btn btn-outline btn-sm" data-action="download-server-backup" data-file="${escapeHtml(b.fileName)}">Скачать</button>
                      <button class="btn btn-outline btn-sm" data-action="restore-server-backup" data-file="${escapeHtml(b.fileName)}">Восстановить</button>
                    </div>
                  </td>
                </tr>
              `).join('')}
            </tbody>
          </table>`}
    </div>
  `;
}
