import express from 'express';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { GoogleGenAI, Type, type FunctionDeclaration } from '@google/genai';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);

const PORT = Number(process.env.PORT || 3000);
const IS_PROD = process.env.NODE_ENV === 'production';

const app = express();
app.use(express.json({ limit: '2mb' }));

// Shared Gemini client utility (server-side ONLY)
function getGeminiClient(): GoogleGenAI | null {
  const apiKey = process.env.GEMINI_API_KEY;
  if (!apiKey) return null;
  return new GoogleGenAI({
    apiKey,
    httpOptions: {
      headers: {
        'User-Agent': 'aistudio-build',
      },
    },
  });
}

// In-memory state mirror for Orbi Remote endpoints (ported from remote_server.py)
interface RemoteState {
  busy: boolean;
  model_label: string;
  messages: Array<{ role: string; text: string; model?: string }>;
  steps: Array<{ desc: string; status: string }>;
  pin: string;
  pendingCommands: string[];
}

const remoteState: RemoteState = {
  busy: false,
  model_label: 'Gemini 4 Hydrogen',
  messages: [],
  steps: [],
  pin: '482916',
  pendingCommands: [],
};

const ORBI_TOOL_DECLARATIONS: FunctionDeclaration[] = [
  {
    name: 'set_timer',
    description: 'Start a live countdown timer in the Orbi Quick Bar.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        seconds: { type: Type.INTEGER, description: 'Duration in seconds (e.g. 300 for 5 minutes).' },
        label: { type: Type.STRING, description: 'Short label for the timer (e.g. Pasta, Break, 5m timer).' },
      },
      required: ['seconds'],
    },
  },
  {
    name: 'control_lights',
    description: 'Control IKEA TRÅDFRI smart home lights (turn on, off, toggle, or set brightness 0-100).',
    parameters: {
      type: Type.OBJECT,
      properties: {
        action: { type: Type.STRING, description: 'One of: on, off, toggle' },
        target: { type: Type.STRING, description: 'Light name or "all"' },
        brightness: { type: Type.INTEGER, description: 'Optional brightness percentage 0-100' },
      },
      required: ['action'],
    },
  },
  {
    name: 'set_volume',
    description: 'Set or adjust Orbi audio volume (0 to 100).',
    parameters: {
      type: Type.OBJECT,
      properties: {
        level: { type: Type.INTEGER, description: 'Target volume percentage 0-100' },
      },
      required: ['level'],
    },
  },
  {
    name: 'remember_note',
    description: 'Save a short note to Orbi memory.',
    parameters: {
      type: Type.OBJECT,
      properties: {
        note: { type: Type.STRING, description: 'The note content to remember.' },
      },
      required: ['note'],
    },
  },
];

// Health endpoint
app.get('/api/health', (_req, res) => {
  res.json({
    ok: true,
    geminiConfigured: Boolean(process.env.GEMINI_API_KEY),
    runtime: 'node',
  });
});

// Sync state from UI -> server for Remote companion endpoints
app.post('/api/remote/sync', (req, res) => {
  const { busy, model_label, messages, steps, pin } = req.body || {};
  if (typeof busy === 'boolean') remoteState.busy = busy;
  if (typeof model_label === 'string') remoteState.model_label = model_label;
  if (Array.isArray(messages)) remoteState.messages = messages.slice(-40);
  if (Array.isArray(steps)) remoteState.steps = steps.slice(-20);
  if (typeof pin === 'string' && pin.length >= 4) remoteState.pin = pin;
  const queued = remoteState.pendingCommands.splice(0, remoteState.pendingCommands.length);
  res.json({ ok: true, queued });
});

function checkPin(req: express.Request): boolean {
  const got = String(req.headers['x-orbi-pin'] || req.query.pin || '');
  return Boolean(remoteState.pin) && got === remoteState.pin;
}

app.get('/api/state', (req, res) => {
  if (!checkPin(req)) {
    res.status(401).json({ error: 'unauthorized' });
    return;
  }
  res.json({
    busy: remoteState.busy,
    model_label: remoteState.model_label,
    messages: remoteState.messages,
    steps: remoteState.steps,
  });
});

app.post('/api/send', (req, res) => {
  if (!checkPin(req)) {
    res.status(401).json({ error: 'unauthorized' });
    return;
  }
  const text = String(req.body?.text || '').trim();
  if (!text) {
    res.status(400).json({ error: 'empty' });
    return;
  }
  remoteState.pendingCommands.push(text);
  res.json({ ok: true });
});

app.post('/api/stop', (req, res) => {
  if (!checkPin(req)) {
    res.status(401).json({ error: 'unauthorized' });
    return;
  }
  remoteState.busy = false;
  res.json({ ok: true });
});

app.post('/api/new_chat', (req, res) => {
  if (!checkPin(req)) {
    res.status(401).json({ error: 'unauthorized' });
    return;
  }
  remoteState.messages = [];
  remoteState.steps = [];
  res.json({ ok: true });
});

// Real server-side Gemini streaming chat endpoint with Orbi tool support
app.post('/api/chat', async (req, res) => {
  const {
    message,
    history = [],
    model = 'gemini-4-hydrogen',
    lang = 'en',
    spoken = false,
    contextSummary = '',
  } = req.body || {};

  if (!message || typeof message !== 'string') {
    res.status(400).json({ error: 'Message is required.' });
    return;
  }

  const allowedModels = new Set(['gemini-4-hydrogen', 'gemini-3.1-flash-lite']);
  const targetModel = allowedModels.has(model) ? model : 'gemini-4-hydrogen';

  const ai = getGeminiClient();
  if (!ai) {
    res.status(503).json({
      error:
        'GEMINI_API_KEY is not configured in Settings > Secrets. You can still use Orbi Tools (Local) for instant commands, timers, math, notes, and lights.',
    });
    return;
  }

  res.setHeader('Content-Type', 'text/event-stream; charset=utf-8');
  res.setHeader('Cache-Control', 'no-cache, no-transform');
  res.setHeader('Connection', 'keep-alive');

  const sendEvent = (event: string, payload: unknown) => {
    res.write(`event: ${event}\ndata: ${JSON.stringify(payload)}\n\n`);
  };

  try {
    const langInstruction =
      lang === 'fi'
        ? 'Reply naturally in Finnish (suomi) unless the user explicitly writes in another language.'
        : 'Reply clearly and concisely in English unless the user writes in another language.';

    const spokenInstruction = spoken
      ? 'The user spoke this request aloud: keep your answer concise, natural, and easy to listen to.'
      : 'Use clean Markdown formatting (headings, bullet lists, fenced code blocks with language tags) when helpful.';

    const systemInstruction = [
      'You are an AI assistant inside Orbi Studio Cockpit. Answer directly as yourself with no theatrical persona or filler.',
      langInstruction,
      spokenInstruction,
      'You have live client-side tools (set_timer, control_lights, set_volume, remember_note). Call them when the user asks to set timers, control smart home lights, adjust volume, or save notes.',
      contextSummary ? `Current cockpit state: ${contextSummary}` : '',
    ]
      .filter(Boolean)
      .join('\n');

    const contents: Array<{ role: 'user' | 'model'; parts: Array<{ text: string }> }> = [];
    if (Array.isArray(history)) {
      for (const turn of history.slice(-16)) {
        if (turn && (turn.role === 'user' || turn.role === 'model') && typeof turn.text === 'string' && turn.text.trim()) {
          contents.push({ role: turn.role, parts: [{ text: turn.text }] });
        }
      }
    }
    contents.push({ role: 'user', parts: [{ text: message }] });

    const stepStart = Date.now();
    sendEvent('step', {
      id: 'step_gemini_query',
      desc: `Querying ${targetModel}`,
      cmd: `models.generateContentStream(${targetModel})`,
      status: 'running',
      duration: 0,
    });

    const stream = await ai.models.generateContentStream({
      model: targetModel,
      contents,
      config: {
        systemInstruction,
        tools: [{ functionDeclarations: ORBI_TOOL_DECLARATIONS }],
      },
    });

    let fullText = '';
    let inputTokens = 0;
    let outputTokens = 0;
    const toolCalls: Array<{ name: string; args: Record<string, unknown> }> = [];

    for await (const chunk of stream) {
      if (chunk.text) {
        fullText += chunk.text;
        sendEvent('delta', { text: chunk.text });
      }
      if (chunk.functionCalls && chunk.functionCalls.length > 0) {
        for (const fc of chunk.functionCalls) {
          if (fc.name) {
            toolCalls.push({
              name: fc.name,
              args: (fc.args as Record<string, unknown>) || {},
            });
            sendEvent('tool', { name: fc.name, args: fc.args || {} });
          }
        }
      }
      if (chunk.usageMetadata) {
        inputTokens = chunk.usageMetadata.promptTokenCount || inputTokens;
        outputTokens = chunk.usageMetadata.candidatesTokenCount || outputTokens;
      }
    }

    const dur = Math.max(0.1, Number(((Date.now() - stepStart) / 1000).toFixed(1)));
    sendEvent('step', {
      id: 'step_gemini_query',
      desc: `Querying ${targetModel}`,
      cmd: `models.generateContentStream(${targetModel})`,
      status: 'done',
      duration: dur,
    });

    // If model emitted tool calls with no text summary, synthesize a concise confirmation
    if (!fullText.trim() && toolCalls.length > 0) {
      const summary = toolCalls
        .map((tc) => `Executed \`${tc.name}\`(${JSON.stringify(tc.args)})`)
        .join(' · ');
      fullText = summary;
      sendEvent('delta', { text: summary });
    }

    sendEvent('done', {
      text: fullText,
      model: targetModel,
      inputTokens,
      outputTokens,
      toolCalls,
    });
    res.end();
  } catch (err: unknown) {
    const errMsg = err instanceof Error ? err.message : String(err);
    sendEvent('step', {
      id: 'step_gemini_query',
      desc: `Querying ${targetModel}`,
      status: 'error',
      duration: 0,
    });
    sendEvent('error', { error: errMsg });
    res.end();
  }
});

async function startServer() {
  if (!IS_PROD) {
    const { createServer: createViteServer } = await import('vite');
    const vite = await createViteServer({
      server: { middlewareMode: true },
      appType: 'spa',
    });
    app.use(vite.middlewares);
  } else {
    const distDir = path.join(__dirname, 'dist');
    app.use(express.static(distDir));
    app.get('/{*splat}', (_req, res) => {
      res.sendFile(path.join(distDir, 'index.html'));
    });
  }

  app.listen(PORT, '0.0.0.0', () => {
    console.log(`Orbi Studio Cockpit server listening on http://0.0.0.0:${PORT}`);
  });
}

startServer().catch((err) => {
  console.error('Failed to start Orbi server:', err);
  process.exit(1);
});
