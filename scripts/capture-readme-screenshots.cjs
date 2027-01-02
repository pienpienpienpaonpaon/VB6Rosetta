'use strict';

const assert = require('node:assert/strict');
const { spawn } = require('node:child_process');
const { existsSync } = require('node:fs');
const { mkdir, mkdtemp, readFile, rm, writeFile } = require('node:fs/promises');
const { tmpdir } = require('node:os');
const { join, resolve } = require('node:path');
const { pathToFileURL } = require('node:url');
const { setTimeout: pause } = require('node:timers/promises');

const REPO_ROOT = resolve(__dirname, '..');
const DEFAULT_INPUT_DIR = join(REPO_ROOT, 'target', 'readme-demo', 'output');
const DEFAULT_OUTPUT_DIR = join(REPO_ROOT, 'doc', 'images');

const CANDIDATE_BROWSERS = [
    // Windows
    'C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe',
    'C:\\Program Files (x86)\\Google\\Chrome\\Application\\chrome.exe',
    'C:\\Program Files (x86)\\Microsoft\\Edge\\Application\\msedge.exe',
    'C:\\Program Files\\Microsoft\\Edge\\Application\\msedge.exe',
    // macOS
    '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome',
    '/Applications/Chromium.app/Contents/MacOS/Chromium',
    '/Applications/Microsoft Edge.app/Contents/MacOS/Microsoft Edge',
    // Linux
    '/usr/bin/google-chrome',
    '/usr/bin/google-chrome-stable',
    '/usr/bin/chromium',
    '/usr/bin/chromium-browser',
    '/usr/bin/microsoft-edge'
];

function printHelp() {
    console.log(`Usage: node scripts/capture-readme-screenshots.cjs [options]

Capture the four README sample screenshots from a converted OrderManager output directory.

Options:
  --input-dir <dir>   Converted output directory (default: target/readme-demo/output)
  --output-dir <dir>  Directory to write PNG files (default: doc/images)
  --chrome <path>     Path to Chrome / Chromium / Edge executable (or set CHROME_PATH)
  --help              Show this help and exit`);
}

function parseArgs(argv) {
    const options = {
        inputDir: DEFAULT_INPUT_DIR,
        outputDir: DEFAULT_OUTPUT_DIR,
        chromePath: process.env.CHROME_PATH || ''
    };

    for (let i = 0; i < argv.length; i++) {
        const arg = argv[i];
        if (arg === '--help' || arg === '-h') {
            printHelp();
            process.exit(0);
        } else if (arg === '--input-dir') {
            const value = argv[++i];
            if (!value) throw new Error('--input-dir requires a directory path');
            options.inputDir = resolve(value);
        } else if (arg === '--output-dir') {
            const value = argv[++i];
            if (!value) throw new Error('--output-dir requires a directory path');
            options.outputDir = resolve(value);
        } else if (arg === '--chrome') {
            const value = argv[++i];
            if (!value) throw new Error('--chrome requires an executable path');
            options.chromePath = resolve(value);
        } else {
            throw new Error(`Unknown option: ${arg}`);
        }
    }

    return options;
}

function resolveBrowserExecutable(explicitPath) {
    if (explicitPath) {
        if (!existsSync(explicitPath)) {
            throw new Error(`Browser executable not found: ${explicitPath}`);
        }
        return explicitPath;
    }

    for (const candidate of CANDIDATE_BROWSERS) {
        if (existsSync(candidate)) {
            return candidate;
        }
    }

    throw new Error(
        'Chrome / Chromium / Edge executable not found. Pass --chrome <path> or set CHROME_PATH.'
    );
}

async function poll(operation, label, attempts = 150) {
    let lastError;
    for (let attempt = 0; attempt < attempts; attempt++) {
        try {
            const result = await operation();
            if (result) return result;
        } catch (error) {
            lastError = error;
        }
        await pause(100);
    }
    throw new Error(`Timed out waiting for ${label}`, { cause: lastError });
}

async function main() {
    const options = parseArgs(process.argv.slice(2));
    const browserPath = resolveBrowserExecutable(options.chromePath);
    const inputDir = options.inputDir;
    const outputDir = options.outputDir;

    const requiredFiles = [
        join(inputDir, 'index.html'),
        join(inputDir, 'html', 'frmOrderInquiry.html'),
        join(inputDir, 'logic', 'frmOrderInquiry_logic.html'),
        join(inputDir, 'xaml', 'frmOrderInquiry.xaml.html')
    ];
    for (const file of requiredFiles) {
        if (!existsSync(file)) {
            throw new Error(`Required converted file not found: ${file}`);
        }
    }

    await mkdir(outputDir, { recursive: true });

    const profile = await mkdtemp(join(tmpdir(), 'vb6rosetta-shot-'));
    const browser = spawn(
        browserPath,
        [
            '--headless=new',
            '--remote-debugging-port=0',
            '--no-first-run',
            '--no-default-browser-check',
            '--disable-gpu',
            '--disable-background-networking',
            '--disable-component-update',
            '--disable-sync',
            '--hide-scrollbars',
            `--user-data-dir=${profile}`,
            'about:blank'
        ],
        { windowsHide: true, stdio: 'ignore' }
    );

    let socket;
    try {
        const port = await poll(async () => {
            const raw = await readFile(join(profile, 'DevToolsActivePort'), 'utf8');
            return raw.split('\n')[0].trim();
        }, 'DevToolsActivePort');

        const pages = await (await fetch(`http://127.0.0.1:${port}/json/list`)).json();
        const page = pages.find((p) => p.type === 'page');
        assert.ok(page, 'No browser page target found');

        socket = new WebSocket(page.webSocketDebuggerUrl);
        await new Promise((ok, fail) => {
            socket.addEventListener('open', ok, { once: true });
            socket.addEventListener('error', fail, { once: true });
        });

        const pending = new Map();
        let seq = 0;
        socket.addEventListener('message', ({ data }) => {
            const msg = JSON.parse(data);
            if (msg.id === undefined) return;
            const entry = pending.get(msg.id);
            if (!entry) return;
            pending.delete(msg.id);
            if (msg.error) entry.fail(new Error(`${entry.method}: ${JSON.stringify(msg.error)}`));
            else entry.ok(msg.result);
        });

        const send = (method, params = {}) =>
            new Promise((ok, fail) => {
                const id = ++seq;
                const timer = setTimeout(() => {
                    pending.delete(id);
                    fail(new Error(`${method} timed out`));
                }, 15000);
                pending.set(id, {
                    method,
                    ok: (r) => {
                        clearTimeout(timer);
                        ok(r);
                    },
                    fail: (e) => {
                        clearTimeout(timer);
                        fail(e);
                    }
                });
                socket.send(JSON.stringify({ id, method, params }));
            });

        const evaluate = async (expression) => {
            const res = await send('Runtime.evaluate', {
                expression,
                returnByValue: true,
                awaitPromise: true
            });
            if (res.exceptionDetails) {
                throw new Error(
                    res.exceptionDetails.exception?.description || res.exceptionDetails.text
                );
            }
            return res.result.value;
        };

        const setViewport = async (width, height) => {
            await send('Emulation.setDeviceMetricsOverride', {
                width,
                height,
                deviceScaleFactor: 1,
                mobile: false
            });
        };

        const navigate = async (...segments) => {
            const url = pathToFileURL(join(inputDir, ...segments)).href;
            const res = await send('Page.navigate', { url });
            assert.equal(res.errorText, undefined, `Navigation failed: ${res.errorText}`);
            await poll(
                () =>
                    evaluate(
                        `location.href === ${JSON.stringify(url)} && document.readyState === 'complete'`
                    ),
                `page load ${segments.join('/')}`
            );
            await evaluate('document.fonts ? document.fonts.ready : Promise.resolve()');
            await pause(250);
        };

        const capture = async (fileName, width, height) => {
            await setViewport(width, height);
            await pause(200);
            const { data } = await send('Page.captureScreenshot', {
                format: 'png',
                clip: { x: 0, y: 0, width, height, scale: 1 }
            });
            const outPath = join(outputDir, fileName);
            await writeFile(outPath, Buffer.from(data, 'base64'));
            const metrics = {
                scrollHeight: await evaluate('document.documentElement.scrollHeight'),
                scrollWidth: await evaluate('document.documentElement.scrollWidth')
            };
            console.log(
                `Captured ${fileName} (${width}x${height}, page=${metrics.scrollWidth}x${metrics.scrollHeight})`
            );
        };

        // 1. Screen design (html/frmOrderInquiry.html)
        await setViewport(1280, 1080);
        await navigate('html', 'frmOrderInquiry.html');
        const screenHeight = await evaluate(`(() => {
            const table = document.querySelector('table');
            if (!table) return 960;
            const rows = table.querySelectorAll('tbody tr');
            const targetRow = rows[Math.min(4, rows.length - 1)] || table;
            return Math.max(940, Math.min(1080, Math.ceil(targetRow.getBoundingClientRect().bottom + 24)));
        })()`);
        await capture('screen-design.png', 1280, screenHeight);

        // 2. Project index + transition diagram (index.html)
        await setViewport(1280, 1200);
        await navigate('index.html');
        await poll(
            () =>
                evaluate(`(() => {
                    const svg = document.querySelector('#diagram-stage svg');
                    if (!svg) return false;
                    const box = svg.getBoundingClientRect();
                    return box.width > 100 && box.height > 100;
                })()`),
            'Mermaid diagram SVG'
        );
        await pause(300);
        const indexBottom = await evaluate(`(() => {
            const section = document.querySelector('.relation-diagram') || document.querySelector('#diagram-stage') || document.body;
            const rect = section.getBoundingClientRect();
            return Math.ceil(rect.bottom + window.scrollY + 28);
        })()`);
        const clampedIndexHeight = Math.max(800, Math.min(1500, indexBottom));
        await capture('project-index.png', 1280, clampedIndexHeight);

        // 3. Logic specification (logic/frmOrderInquiry_logic.html)
        await setViewport(1280, 1280);
        await navigate('logic', 'frmOrderInquiry_logic.html');
        await poll(
            () =>
                evaluate(`(() => {
                    return document.querySelectorAll('.source-line-link').length > 0 && document.querySelectorAll('.hljs').length > 0;
                })()`),
            'Markdown + highlight.js render'
        );
        await pause(250);
        const logicHeight = await evaluate(`(() => {
            const svg = document.querySelector('.md-diagram svg, .mermaid svg, svg');
            if (!svg) return 1310;
            const box = svg.closest('.code-card, .diagram-card, .mermaid-block, figure') || svg;
            return Math.max(1260, Math.min(1380, Math.ceil(box.getBoundingClientRect().bottom + 28)));
        })()`);
        await capture('logic-spec.png', 1280, logicHeight);

        // 4. WPF XAML viewer (xaml/frmOrderInquiry.xaml.html)
        await setViewport(1280, 1380);
        await navigate('xaml', 'frmOrderInquiry.xaml.html');
        await poll(
            () =>
                evaluate(`(() => {
                    return document.querySelectorAll('.hljs').length > 0 || document.querySelectorAll('.code-line').length > 10;
                })()`),
            'XAML viewer render'
        );
        await pause(250);
        const xamlHeight = await evaluate(`(() => {
            const line52 = document.getElementById('L52') || document.querySelectorAll('[id^="L"]')[51];
            const minH = ${logicHeight};
            if (!line52) return minH;
            return Math.max(minH, Math.min(1380, Math.ceil(line52.getBoundingClientRect().bottom + 24)));
        })()`);
        await capture('wpf-xaml.png', 1280, xamlHeight);
    } finally {
        if (socket) socket.close();
        browser.kill();
        await pause(300);
        await rm(profile, { recursive: true, force: true }).catch(() => {});
    }
}

main().catch((err) => {
    console.error(err);
    process.exit(1);
});
