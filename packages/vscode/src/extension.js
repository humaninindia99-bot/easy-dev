// Easy Dev VS Code extension: terminal split + selection context.
// JetBrains/Zed connect via ACP: `easydev acp`.
const vscode = require("vscode");
function activate(context) {
  let terminal;
  const open = () => {
    if (!terminal || terminal.exitStatus) {
      terminal = vscode.window.createTerminal({ name: "Easy Dev", location: vscode.TerminalLocation.Panel });
      terminal.sendText("easydev");
    }
    terminal.show();
    return terminal;
  };
  context.subscriptions.push(vscode.commands.registerCommand("easydev.open", open));
  context.subscriptions.push(vscode.commands.registerCommand("easydev.sendSelection", () => {
    const editor = vscode.window.activeTextEditor;
    const term = open();
    if (editor) {
      const selection = editor.document.getText(editor.selection);
      const file = vscode.workspace.asRelativePath(editor.document.uri);
      term.sendText(`@${file} ${selection ? "selection: " + selection.replace(/\n/g, " ").slice(0, 2000) : ""}`, false);
    }
  }));
}
function deactivate() {}
module.exports = { activate, deactivate };
