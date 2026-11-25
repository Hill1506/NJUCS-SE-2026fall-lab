const { app, BrowserWindow, ipcMain } = require('electron');
const path = require('node:path');

const smoke = process.argv.includes('--smoke');
if (smoke) app.disableHardwareAcceleration();
const origin = new URL(process.env.HOTEL_API_URL || 'http://127.0.0.1:8080');
if (!['http:', 'https:'].includes(origin.protocol)) throw new Error('Unsupported API protocol');

ipcMain.handle('hotel:health', async () => {
  const response = await fetch(new URL('/api/health', origin), {
    signal: AbortSignal.timeout(5000),
  });
  if (!response.ok) throw new Error('Service unavailable');
  return response.json();
});

ipcMain.handle('hotel:request', async (_event, input) => {
  if (
    !input ||
    typeof input.path !== 'string' ||
    input.path.length > 2000 ||
    !/^\/api\/(auth\/(register|login|logout|me)|hotels(?:\/\d+(?:\/(quote|room-types))?)?|bookings(?:\/(?:mine|\d+(?:\/(pay|decision|cancel|check-in|check-out))?))?|stay\/rooms(?:\/\d+\/clean)?|admin\/refunds(?:\/\d+\/retry)?)(?:\?[^#]*)?$/.test(
      input.path,
    ) ||
    !['GET', 'POST'].includes(input.method)
  )
    throw new Error('Unsupported request');
  const headers = { 'Content-Type': 'application/json' };
  if (typeof input.token === 'string') headers.Authorization = 'Bearer ' + input.token;
  if (typeof input.key === 'string') headers['Idempotency-Key'] = input.key;
  const body = input.body === undefined ? undefined : JSON.stringify(input.body);
  if (body && body.length > 64000) throw new Error('Request too large');
  const response = await fetch(new URL(input.path, origin), {
    method: input.method,
    headers,
    body,
    signal: AbortSignal.timeout(15000),
  });
  return {
    status: response.status,
    data:
      response.status === 204
        ? null
        : await response.text().then((text) => (text ? JSON.parse(text) : null)),
  };
});

app
  .whenReady()
  .then(async () => {
    const window = new BrowserWindow({
      width: 1000,
      height: 760,
      minWidth: 640,
      minHeight: 550,
      show: !smoke,
      webPreferences: {
        preload: path.join(__dirname, 'preload.cjs'),
        contextIsolation: true,
        nodeIntegration: false,
        sandbox: true,
        offscreen: smoke,
      },
    });
    window.webContents.setWindowOpenHandler(() => ({ action: 'deny' }));
    window.webContents.on('will-navigate', (event) => event.preventDefault());
    await window.loadFile(path.join(__dirname, '../dist/index.html'));
    if (smoke) {
      try {
        const result = await window.webContents.executeJavaScript(`(async () => {
        const deadline = Date.now() + 6000;
        while (document.querySelector('button')?.disabled && Date.now() < deadline) {
          await new Promise(resolve => setTimeout(resolve, 50));
        }
        await new Promise(resolve => requestAnimationFrame(() => requestAnimationFrame(resolve)));
        const result = await window.hotel.health();
        return { title: document.title, heading: document.querySelector('h1')?.textContent,
          service: result.service, database: result.database,
          connectedLabels: [...document.querySelectorAll('.checks strong')].filter(e => e.textContent === '已连接').length,
          nodeExposed: typeof window.require !== 'undefined' };
      })()`);
        console.log(JSON.stringify(result));
        if (
          !result.heading ||
          result.service !== 'UP' ||
          result.database !== 'UP' ||
          result.connectedLabels !== 2 ||
          result.nodeExposed
        ) {
          throw new Error('Desktop integration check failed');
        }
        app.exit(0);
      } catch (error) {
        console.error(error.message);
        app.exit(1);
      }
    }
  })
  .catch((error) => {
    console.error(error.message);
    app.exit(1);
  });
app.on('window-all-closed', () => app.quit());
