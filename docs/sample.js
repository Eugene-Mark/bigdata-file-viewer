// Normalized field types for display. These examples do not parse binary files.
const samples = [
  ['orders.parquet', ['order_id:int64','country:string','total:double','shipped:boolean'],[
    [10421,'Japan',128.50,true],[10422,'Canada',64.20,false],[10423,'Italy',215,true],
    [10424,'China',99.95,true],[10425,'Brazil',37.80,false]]],
  ['sensors.orc', ['sensor_id:string','site:string','temp_c:float','samples:int'],[
    ['A-17','Tokyo',21.4,856],['B-03','Oslo',8.6,402],['A-22','Paris',17.9,751],
    ['C-10','Seoul',19.1,947],['B-08','Berlin',15.5,667]]],
  ['users.avro', ['name:string','favorite_color:string?','favorite_numbers:array<int>'],[
    ['Alyssa',null,[3,9,15,20]],['Ben','red',[]],['Sam','blue',[7]],['Mia','green',[1,2]],['Leo',null,[42]]]]
];
const buttons = document.querySelectorAll('.switch button');
const csv = document.querySelector('#csv');
function show(index) {
  buttons.forEach((button,i) => button.setAttribute('aria-pressed',i === index));
  const [name, fields, rows] = samples[index];
  document.querySelector('#file').textContent = name;
  const schema = document.querySelector('#schema');
  const table = document.querySelector('#explore table');
  schema.replaceChildren();
  table.replaceChildren();
  const header = table.createTHead().insertRow();
  const names = fields.map(field => {
    const [key,type] = field.split(':');
    const line = document.createElement('div');
    line.textContent = key;
    line.appendChild(document.createElement('small')).textContent = type;
    schema.append(line);
    header.appendChild(document.createElement('th')).textContent = key;
    return key;
  });
  const body = table.createTBody();
  const format = value => Array.isArray(value) ? JSON.stringify(value) : String(value);
  for (const row of rows) {
    const tr = body.insertRow();
    row.forEach(value => tr.insertCell().textContent = value === null ? 'NULL' : format(value));
  }
  const quote = value => value === null ? '' : '"' + format(value).replaceAll('"','""') + '"';
  const data = [names,...rows].map(row => row.map(quote).join(',')).join('\r\n');
  csv.href = 'data:text/csv;charset=utf-8,' + encodeURIComponent(data);
  csv.download = name.split('.')[0] + '.csv';
  document.querySelector('#explore .scroll').scrollLeft = 0;
}
buttons.forEach((button,i) => button.onclick = () => show(i));
show(0);

const previews = document.querySelectorAll('[data-preview]');
for (const button of previews) {
  button.addEventListener('click', () => {
    for (const entry of previews) {
      entry.setAttribute('aria-pressed', entry === button);
      document.getElementById(entry.dataset.preview).hidden = entry !== button;
    }
  });
}
