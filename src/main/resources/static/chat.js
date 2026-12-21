function formatTime(isoString) {
	if (!isoString) {
		return "";
	}
	const date = new Date(isoString);
	if (Number.isNaN(date.getTime())) {
		return "";
	}
	return date.toLocaleTimeString("vi-VN", { hour: "2-digit", minute: "2-digit" });
}

function generateRoomId() {
	const rand = Math.random().toString(36).slice(2, 7);
	return "kh-" + rand;
}

function setStatus(el, online, text) {
	el.classList.toggle("online", online);
	const label = el.querySelector(".status-text");
	if (label) {
		label.textContent = text;
	}
}

function createStompClient(onConnect, onDisconnect) {
	const client = new StompJs.Client({
		webSocketFactory: () => new SockJS("/ws-chat"),
		reconnectDelay: 4000,
		onConnect: () => onConnect(client),
		onWebSocketClose: () => onDisconnect(),
		onStompError: (frame) => {
			console.error("STOMP error:", frame.headers["message"]);
		}
	});
	client.activate();
	return client;
}

function renderMessage(container, msg, selfRole) {
	const empty = container.querySelector(".empty");
	if (empty) {
		empty.remove();
	}

	const item = document.createElement("div");
	if (msg.role === "SYSTEM") {
		item.className = "msg system";
		item.textContent = `${msg.content} (${formatTime(msg.timestamp)})`;
	} else {
		item.className = msg.role === selfRole ? "msg self" : "msg other";

		const meta = document.createElement("div");
		meta.className = "msg-meta";
		const roleLabel = msg.role === "SUPPORT" ? "Hỗ trợ" : "Khách hàng";
		meta.textContent = `${msg.sender} · ${roleLabel} · ${formatTime(msg.timestamp)}`;

		const body = document.createElement("div");
		body.textContent = msg.content;

		item.appendChild(meta);
		item.appendChild(body);
	}

	container.appendChild(item);
	container.scrollTop = container.scrollHeight;
}
