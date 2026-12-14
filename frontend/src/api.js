export async function request(path, body, username, method = body === undefined ? "GET" : "POST") {
    const headers = {};
    if (username) headers["X-Assistant-Account"] = username;
    const options = {headers, method};
    if (body instanceof FormData) {
        options.body = body;
    } else if (body !== undefined) {
        headers["Content-Type"] = "application/json";
        options.body = JSON.stringify(body);
    }
    const response = await fetch(path, options);
    if (!response.ok) {
        const data = await response.json().catch(() => ({}));
        const error = new Error(data.error || "请求失败，请重试。");
        error.status = response.status;
        throw error;
    }
    return response;
}

export async function json(path, body, username, method) {
    const response = await request(path, body, username, method);
    return response.json();
}

export async function consume(response, onEvent) {
    if (!response.body) throw new Error("当前浏览器无法读取流式回复，请更新浏览器。");
    const reader = response.body.getReader();
    const decoder = new TextDecoder("utf-8");
    let buffer = "";
    try {
        while (true) {
            const {value, done} = await reader.read();
            buffer += decoder.decode(value, {stream: !done});
            let newline;
            while ((newline = buffer.indexOf("\n")) !== -1) {
                const line = buffer.slice(0, newline);
                buffer = buffer.slice(newline + 1);
                if (line.trim()) onEvent(JSON.parse(line));
            }
            if (done) {
                if (buffer.trim()) onEvent(JSON.parse(buffer));
                return;
            }
        }
    } finally {
        reader.releaseLock();
    }
}

