const $ = (s, el = document) => el.querySelector(s)
let token = localStorage.getItem('storeOwnerToken') || ''
const gate = $('#gate'), bench = $('#bench')
async function api(path, init = {}) {
  const res = await fetch(path, { ...init, headers: { 'X-Admin-Token': token, ...(init.headers || {}) } })
  const data = await res.json().catch(() => ({}))
  if (!res.ok) throw new Error((data.errors || []).map((e) => `${e.field}: ${e.message}`).join('；') || `请求失败 ${res.status}`)
  return data
}
function show() { gate.hidden = !!token; bench.hidden = !token; if (token) { loadApps(); loadPlugins() } }
$('#doLogin').onclick = async () => { token = $('#loginToken').value.trim(); try { await api('/api/v1/admin/author-applications'); localStorage.setItem('storeOwnerToken', token); show() } catch (e) { token = ''; alert(e.message) } }
$('#logout').onclick = () => { token = ''; localStorage.removeItem('storeOwnerToken'); show() }
const ST = { pending: '待审核', approved: '已通过', rejected: '已拒绝', approved_plugin: '已上架' }
async function loadApps() {
  const box = $('#apps'); box.innerHTML = ''
  try {
    const d = await api('/api/v1/admin/author-applications')
    if (!d.applications.length) { box.innerHTML = '<p class="empty">暂无申请</p>'; return }
    for (const a of d.applications) {
      const card = document.createElement('article'); card.className = 'card'
      const head = document.createElement('div'); head.className = 'card-head'
      head.innerHTML = `<div><h2 class="title">${a.name} · ${a.account}</h2><p class="meta">${a.contact || ''} ${a.reason ? ' · ' + a.reason : ''}</p></div>`
      const st = document.createElement('span'); st.className = 'status'; st.textContent = ST[a.status] || a.status; st.dataset.status = a.status; head.appendChild(st)
      if (a.status === 'pending') {
        const ok = document.createElement('button'); ok.className = 'btn small'; ok.textContent = '通过'
        ok.onclick = async () => { try { const r = await api(`/api/v1/admin/author-applications/${a.id}/review`, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ action: 'approve' }) }); alert('已通过，邀请码：' + r.inviteCode); loadApps() } catch (e) { alert(e.message) } }
        const no = document.createElement('button'); no.className = 'btn ghost small'; no.textContent = '拒绝'
        no.onclick = async () => { const note = prompt('拒绝理由（可选）') || ''; try { await api(`/api/v1/admin/author-applications/${a.id}/review`, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ action: 'reject', note }) }); loadApps() } catch (e) { alert(e.message) } }
        head.appendChild(ok); head.appendChild(no)
      }
      if (a.status === 'approved' && a.invite_code) { const c = document.createElement('code'); c.textContent = a.invite_code; head.appendChild(c) }
      card.appendChild(head); box.appendChild(card)
    }
  } catch (e) { box.innerHTML = `<p class="empty">${e.message}</p>` }
}
async function loadPlugins() {
  const box = $('#plugins'); box.innerHTML = ''
  try {
    const d = await api('/api/v1/admin/plugins')
    for (const p of d.plugins) {
      const card = document.createElement('article'); card.className = 'card'
      const head = document.createElement('div'); head.className = 'card-head'
      head.innerHTML = `<div><h2 class="title">${p.name}（${p.id}）</h2><p class="meta">最新 ${p.latest || '-'} · ${p.status}</p></div>`
      const b = document.createElement('button'); b.className = 'btn ghost small'; b.textContent = p.status === 'approved' ? '下架' : '上架'
      b.onclick = async () => { try { await api(`/api/v1/admin/plugins/${encodeURIComponent(p.id)}/visibility`, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ listed: p.status !== 'approved' }) }); loadPlugins() } catch (e) { alert(e.message) } }
      head.appendChild(b); card.appendChild(head); box.appendChild(card)
    }
  } catch (e) { box.innerHTML = `<p class="empty">${e.message}</p>` }
}
show()
