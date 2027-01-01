// The colours are taken from the covers: the page, the text on it, and the accent.
const records = [
  ['salt-lines', 'Salt Lines', 'Maren Oak', '#1a49ad', '#f1f6ff', '#2b6be0'],
  ['night-tram', 'Night Tram', 'Kolo Vey', '#f67b20', '#1b110d', '#e8690c'],
  ['paper-suns', 'Paper Suns', 'Ada Valen', '#b3300f', '#fff3da', '#d4401c'],
  ['greenhouse', 'Greenhouse', 'Fern & Wire', '#14532d', '#e6f5da', '#23854a'],
  ['velvet-static', 'Velvet Static', 'Lumen Row', '#ff8fc4', '#3b0a2f', '#e02d83'],
  ['low-tide-radio', 'Low Tide Radio', 'Harbor Nine', '#6fd6c6', '#04343a', '#12938d'],
  ['ember', 'Ember', 'Juno Ashby', '#7a0f19', '#ffe3d4', '#c22a1e'],
  ['slow-weather', 'Slow Weather', 'Iva Norlund', '#2f435c', '#f1f5fa', '#4a6a92'],
];

const root = document.documentElement;
const covers = document.getElementById('covers');
const backdrop = document.getElementById('backdrop');
const shot = document.getElementById('shot');

function play([id, title, artist, field, onField, hue]) {
  root.style.setProperty('--field', field);
  root.style.setProperty('--on-field', onField);
  root.style.setProperty('--hue', hue);
  backdrop.src = `img/covers/${id}.svg`;
  shot.src = `img/screens/player-${id}.webp`;
  shot.alt = `The player with ${title} by ${artist}`;
  for (const button of covers.children) button.setAttribute('aria-pressed', button.dataset.id === id);
}

for (const record of records) {
  const [id, title, artist] = record;
  const button = document.createElement('button');
  button.type = 'button';
  button.dataset.id = id;
  button.title = `${title}, ${artist}`;
  const cover = new Image(92, 92);
  cover.src = `img/covers/${id}.svg`;
  cover.alt = button.title;
  button.append(cover);
  button.addEventListener('click', () => play(record));
  covers.append(button);
}
play(records[0]);

const lines = [...document.getElementById('lines').children];
let line = 0;
lines[0].classList.add('now');
if (!matchMedia('(prefers-reduced-motion: reduce)').matches) {
  setInterval(() => {
    lines[line].classList.remove('now');
    line = (line + 1) % lines.length;
    lines[line].classList.add('now');
  }, 2600);
}
