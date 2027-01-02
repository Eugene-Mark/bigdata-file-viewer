// Reproduce the six downloadable files without a database or an upload.
(() => {
  const lab = document.querySelector('.lab');
  const get = id => lab.querySelector('#' + id);
  const months = lab.querySelectorAll('[data-month]');
  const quantities = [1,2,3,4,5,6,7,8,9,10, 2,2,1,3,5,5,6,6,7,8, 1,2,2,3,5,5,6,7,8,9];
  const orders = Array.from({length: 4500}, (_, i) => ({
    id: i + 1,
    month: '0' + (1 + Math.floor(i / 1500)),
    quantity: quantities[i % quantities.length],
    status: i % 2 ? 'PAID' : 'PENDING',
    amount: ((i + 1) * 1123 / 100).toFixed(2)
  }));
  let month = '02', exact = null, descending = true, page = 0;
  let matches, url;
  const size = 5;
  const number = n => n.toLocaleString('en-US');
  const values = row => [row.id, row.status, row.quantity, row.amount];

  function renderPage() {
    const start = page * size;
    const body = get('order-rows');
    body.replaceChildren();
    for (const row of matches.slice(start, start + size)) {
      const tr = body.insertRow();
      for (const value of values(row)) tr.insertCell().textContent = value;
    }
    get('previous').disabled = page === 0;
    get('next').disabled = start + size >= matches.length;
    get('order-page').textContent = number(start + 1) + '–' + number(Math.min(start + size, matches.length)) + ' of ' + number(matches.length);
  }

  const bars = Array.from({length: 10}, (_, index) => {
    const button = document.createElement('button');
    const fill = document.createElement('span');
    const value = index + 1;
    button.append(fill, String(value));
    button.onclick = () => {
      exact = exact === value ? null : value;
      update();
    };
    get('histogram').append(button);
    return button;
  });

  function update() {
    page = 0;
    const minimum = Number(get('minimum').value);
    const conditions = [];
    if (month) conditions.push("month = '" + month + "'");
    if (exact) conditions.push('quantity = ' + exact);
    else if (minimum > 1) conditions.push('quantity >= ' + minimum);
    get('condition').textContent = conditions.join(' AND ') || 'TRUE';
    get('copy-condition').textContent = 'Copy SQL';
    months.forEach(b => b.setAttribute('aria-pressed', b.dataset.month === month));
    matches = orders.filter(r => (!month || r.month === month) &&
      (exact ? r.quantity === exact : r.quantity >= minimum));
    if (descending) matches.reverse();
    const sort = get('sort-order');
    sort.textContent = descending ? 'orderId ↓' : 'orderId ↑';
    sort.parentElement.setAttribute('aria-sort', descending ? 'descending' : 'ascending');
    const files = new Set(matches.map(row => Math.floor((row.id - 1) / 750)));
    get('matches').textContent = number(matches.length) + ' orders · ' + files.size + ' files';
    const counts = Array(10).fill(0);
    let total = 0;
    for (const row of matches) {
      counts[row.quantity - 1]++;
      total += row.quantity;
    }
    get('mean').textContent = 'Mean ' + (total / matches.length).toFixed(1) + ' items per order';
    const max = Math.max(...counts);
    bars.forEach((bar, i) => {
      const count = counts[i];
      bar.disabled = i + 1 < minimum;
      bar.setAttribute('aria-pressed', exact === i + 1);
      bar.title = 'Quantity ' + (i + 1) + ' · ' + number(count) + ' orders';
      bar.setAttribute('aria-label', bar.title);
      bar.firstChild.style.height = (100 * count / max) + 'px';
    });
    get('bar-hint').textContent = exact ? 'Select ' + exact + ' again to restore the range.' : 'Most common quantity: ' + (counts.indexOf(max) + 1) + ' (' + number(max) + ' orders). Pick a bar to filter.';
    renderPage();
    if (url) URL.revokeObjectURL(url);
    const csv = ['orderId,status,quantity,amount', ...matches.map(r => values(r).join(','))].join('\r\n');
    url = URL.createObjectURL(new Blob([csv], {type:'text/csv;charset=utf-8'}));
    get('save-orders').href = url;
  }

  months.forEach(b => b.onclick = () => { month = b.dataset.month; update(); });
  get('minimum').onchange = () => { exact = null; update(); };
  get('sort-order').onclick = () => { descending = !descending; update(); };
  get('previous').onclick = () => { page--; renderPage(); };
  get('next').onclick = () => { page++; renderPage(); };
  get('clear-orders').onclick = () => {
    month = '';
    exact = null;
    get('minimum').value = '1';
    update();
  };
  get('copy-condition').onclick = async () => {
    const code = get('condition');
    try {
      await navigator.clipboard.writeText(code.textContent);
      get('copy-condition').textContent = 'Copied';
    } catch {
      window.getSelection().selectAllChildren(code);
      get('copy-condition').textContent = 'Text selected';
    }
  };
  update();
  lab.hidden = false;
})();
