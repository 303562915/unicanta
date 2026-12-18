const SMTP_HOST = "smtp.qq.com";
const SMTP_PORT = 465;

function b64utf8(text) {
  const bytes = new TextEncoder().encode(String(text));
  let binary = "";
  for (const byte of bytes) binary += String.fromCharCode(byte);
  return btoa(binary);
}

function encodeWord(text) {
  return `=?UTF-8?B?${b64utf8(text)}?=`;
}

function wrapBase64(value) {
  const lines = [];
  for (let offset = 0; offset < value.length; offset += 76) lines.push(value.slice(offset, offset + 76));
  return lines.join("\r\n");
}

/** 通过 Foxmail（QQ 邮箱）SMTP 发一封纯文本邮件。凭据来自 Worker secret。 */
export async function sendSmtpMail(env, { to, subject, text }) {
  const user = String(env.FOXMAIL_USER || "").trim();
  const authCode = String(env.FOXMAIL_AUTH_CODE || "").trim();
  if (!user || !authCode) throw new Error("smtp_not_configured");
  const { connect } = await import(/* @vite-ignore */ "cloudflare:sockets");
  const socket = connect({ hostname: SMTP_HOST, port: SMTP_PORT }, { secureTransport: "on" });
  const writer = socket.writable.getWriter();
  const reader = socket.readable.getReader();
  const decoder = new TextDecoder();
  const encoder = new TextEncoder();
  let buffer = "";

  async function readReply() {
    for (;;) {
      const lines = buffer.split("\r\n");
      for (let index = 0; index < lines.length - 1; index++) {
        if (/^\d{3} /.test(lines[index])) {
          const reply = lines.slice(0, index + 1).join("\r\n");
          buffer = lines.slice(index + 1).join("\r\n");
          return reply;
        }
      }
      const { value, done } = await reader.read();
      if (done) throw new Error("smtp_connection_closed");
      buffer += decoder.decode(value, { stream: true });
    }
  }

  async function sendLine(line) {
    await writer.write(encoder.encode(`${line}\r\n`));
  }

  async function expect(codes, step) {
    const reply = await readReply();
    const code = Number(reply.slice(0, 3));
    if (!codes.includes(code)) throw new Error(`smtp_${step}_${code}`);
    return reply;
  }

  try {
    await expect([220], "greeting");
    await sendLine("EHLO unicanta-edge.pages.dev");
    await expect([250], "ehlo");
    await sendLine("AUTH LOGIN");
    await expect([334], "auth_login");
    await sendLine(b64utf8(user));
    await expect([334], "auth_user");
    await sendLine(b64utf8(authCode));
    await expect([235], "auth_pass");
    await sendLine(`MAIL FROM:<${user}>`);
    await expect([250], "mail_from");
    await sendLine(`RCPT TO:<${to}>`);
    await expect([250, 251], "rcpt_to");
    await sendLine("DATA");
    await expect([354], "data");
    const message = [
      `From: UniCanta <${user}>`,
      `To: <${to}>`,
      `Subject: ${encodeWord(subject)}`,
      "MIME-Version: 1.0",
      "Content-Type: text/plain; charset=UTF-8",
      "Content-Transfer-Encoding: base64",
      "",
      wrapBase64(b64utf8(text)),
    ].join("\r\n");
    await writer.write(encoder.encode(`${message}\r\n.\r\n`));
    await expect([250], "data_end");
    await sendLine("QUIT");
  } finally {
    try { await writer.close(); } catch {}
    try { await reader.cancel(); } catch {}
    try { socket.close(); } catch {}
  }
}
