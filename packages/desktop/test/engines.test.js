'use strict';
const { test } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const { createEngineBridge, KNOWN_ENGINES, _internals } = require('../src/engines');

test('known engines build headless argv with prompt as one element', () => {
  for (const [id, def] of Object.entries(KNOWN_ENGINES)) {
    const args = def.args('hello world', null);
    assert.equal(args[args.length - 1], 'hello world', id);
    assert.ok(def.names.length >= 1, id);
  }
  assert.deepEqual(KNOWN_ENGINES.claude.args('p', 'm'), ['--model', 'm', '-p', 'p']);
  assert.deepEqual(KNOWN_ENGINES.codex.args('p', null), ['exec', 'p']);
});

test('spawnSpec leaves non-batch files untouched', () => {
  const spec = _internals.spawnSpec('/usr/bin/claude', ['-p', 'a "quoted" prompt']);
  assert.equal(spec.file, '/usr/bin/claude');
  assert.deepEqual(spec.args, ['-p', 'a "quoted" prompt']);
  assert.equal(spec.error, undefined);
});

test('quoteCmdArg doubles trailing backslashes', () => {
  assert.equal(_internals.quoteCmdArg('C:\\dir\\'), '"C:\\dir\\\\"');
  assert.equal(_internals.quoteCmdArg('plain'), '"plain"');
});

test('runEngine rejects unknown engines and empty prompts without spawning', async () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'easydev-desktop-test-'));
  const bridge = createEngineBridge({ userDataDir: dir });
  assert.equal((await bridge.runEngine({ engineId: 'nope', prompt: 'x' })).ok, false);
  assert.equal((await bridge.runEngine({ engineId: 'claude', prompt: '  ' })).ok, false);
  assert.equal(
    (await bridge.runEngine({ engineId: 'claude', prompt: 'x', model: 'bad model!' })).ok,
    false,
  );
  assert.equal((await bridge.runEngine({ engineId: 'custom', prompt: 'x' })).ok, false);
});

test('custom binary + workspace round-trip through settings file', async () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'easydev-desktop-test-'));
  const bridge = createEngineBridge({ userDataDir: dir });
  const fake = path.join(dir, 'my-engine');
  fs.writeFileSync(fake, '#!/bin/sh\necho hi\n');
  assert.equal(bridge.setCustomBinary(fake).ok, true);
  assert.equal(bridge.setCustomBinary(path.join(dir, 'missing')).ok, false);
  assert.equal(bridge.setWorkspace(dir).ok, true);
  assert.equal(bridge.workspaceDir(), dir);
  const { engines, workspace } = await bridge.detectEngines(true);
  assert.equal(workspace, dir);
  const custom = engines.find((e) => e.id === 'custom');
  assert.ok(custom && custom.available);
});

test('main.js: 420px floor, chat route, no fake terminal, approval gate', () => {
  const main = fs.readFileSync(path.join(__dirname, '..', 'src', 'main.js'), 'utf8');
  assert.match(main, /minWidth: 420/);
  assert.match(main, /#\/chat/);
  assert.doesNotMatch(main, /#\/team|terminal\.html|term:input/);
  assert.match(main, /wt\.exe/);
  assert.match(main, /globalShortcut\.register/);
  assert.match(main, /fromMainWindow\(event\)/);
  // Native approval before every engine run.
  assert.match(main, /buttons: \['Run', 'Cancel'\]/);
  assert.ok(
    main.indexOf("buttons: ['Run', 'Cancel']") <
      main.indexOf('engineBridge.runEngine(payload)'),
  );
  // Black-and-white window background, no lime anywhere in the shell.
  assert.match(main, /#FCFCFB/);
  assert.match(main, /#101217/);
  for (const file of ['main.js', 'preload.js', 'offline.html', 'engines.js']) {
    const text = fs.readFileSync(path.join(__dirname, '..', 'src', file), 'utf8');
    assert.doesNotMatch(text, /C8F542/i, file);
  }
  assert.equal(
    fs.existsSync(path.join(__dirname, '..', 'src', 'terminal.html')),
    false,
  );
});
