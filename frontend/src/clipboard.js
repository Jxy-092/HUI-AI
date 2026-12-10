export async function copyText(text) {
    if (navigator.clipboard && window.isSecureContext) {
        try {
            await navigator.clipboard.writeText(text);
            return;
        } catch {
            // Use the selection-based path if the browser denies Clipboard API access.
        }
    }
    const target = document.activeElement;
    const field = document.createElement("textarea");
    field.className = "clipboard-buffer";
    field.value = text;
    field.readOnly = true;
    const container = target?.closest("dialog") || document.body;
    container.append(field);
    try {
        field.select();
        if (!document.execCommand("copy")) throw new Error("浏览器未能写入剪贴板，请手动复制。");
    } finally {
        field.remove();
        target?.focus();
    }
}
