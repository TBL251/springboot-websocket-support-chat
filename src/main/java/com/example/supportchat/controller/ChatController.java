package com.example.supportchat.controller;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

import com.example.supportchat.model.ChatMessage;
import com.example.supportchat.model.ChatMessage.MessageType;
import com.example.supportchat.model.ChatMessage.Role;

import org.springframework.http.ResponseEntity;
import org.springframework.messaging.handler.annotation.DestinationVariable;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ChatController {

	private static final int MAX_HISTORY = 100;
	private static final int MAX_CONTENT_LENGTH = 1000;
	private static final Pattern SAFE_ROOM_ID = Pattern.compile("^[a-zA-Z0-9_-]{1,64}$");

	private final SimpMessagingTemplate messagingTemplate;
	// shortcut: in-memory storage resets on restart; replace with a database for production use.
	private final Map<String, RoomSummary> rooms = new ConcurrentHashMap<>();
	private final Map<String, Deque<ChatMessage>> history = new ConcurrentHashMap<>();

	public ChatController(SimpMessagingTemplate messagingTemplate) {
		this.messagingTemplate = messagingTemplate;
	}

	public record RoomSummary(
			String roomId,
			String customerName,
			String lastMessage,
			String updatedAt
	) {}

	@MessageMapping("/chat/{roomId}/join")
	public void joinRoom(@DestinationVariable String roomId, @Payload ChatMessage incoming) {
		String cleanRoomId = validateRoomId(roomId);
		if (cleanRoomId == null) {
			return;
		}
		String sender = normalizeName(incoming.sender(), "Khách hàng");
		Role role = incoming.role() == Role.SUPPORT ? Role.SUPPORT : Role.CUSTOMER;
		String now = Instant.now().toString();

		String noticeText = role == Role.SUPPORT
				? sender + " (hỗ trợ) đã tham gia phòng."
				: sender + " đã bắt đầu cuộc trò chuyện.";

		ChatMessage notice = new ChatMessage(
				cleanRoomId, "Hệ thống", Role.SYSTEM, noticeText, MessageType.JOIN, now);

		saveMessage(cleanRoomId, notice);
		if (role == Role.CUSTOMER) {
			rooms.put(cleanRoomId, new RoomSummary(cleanRoomId, sender, noticeText, now));
		} else {
			rooms.compute(cleanRoomId, (id, existing) -> new RoomSummary(
					id,
					existing != null ? existing.customerName() : "Khách hàng",
					noticeText,
					now));
		}

		messagingTemplate.convertAndSend("/topic/rooms/" + cleanRoomId, notice);
		broadcastRooms();
	}

	@MessageMapping("/chat/{roomId}/send")
	public void sendMessage(@DestinationVariable String roomId, @Payload ChatMessage incoming) {
		String cleanRoomId = validateRoomId(roomId);
		if (cleanRoomId == null || incoming.content() == null) {
			return;
		}
		String content = incoming.content().trim();
		if (content.isEmpty()) {
			return;
		}
		if (content.length() > MAX_CONTENT_LENGTH) {
			content = content.substring(0, MAX_CONTENT_LENGTH);
		}

		Role role = incoming.role() == Role.SUPPORT ? Role.SUPPORT : Role.CUSTOMER;
		String sender = normalizeName(incoming.sender(), role == Role.SUPPORT ? "Hỗ trợ viên" : "Khách hàng");
		String now = Instant.now().toString();

		ChatMessage saved = new ChatMessage(cleanRoomId, sender, role, content, MessageType.CHAT, now);
		saveMessage(cleanRoomId, saved);

		String customerFallback = role == Role.CUSTOMER ? sender : "Khách hàng";
		String preview = content;
		rooms.compute(cleanRoomId, (id, existing) -> new RoomSummary(
				id,
				existing != null ? existing.customerName() : customerFallback,
				preview,
				now));

		messagingTemplate.convertAndSend("/topic/rooms/" + cleanRoomId, saved);
		broadcastRooms();
	}

	@MessageMapping("/chat/{roomId}/leave")
	public void leaveRoom(@DestinationVariable String roomId, @Payload ChatMessage incoming) {
		String cleanRoomId = validateRoomId(roomId);
		if (cleanRoomId == null) {
			return;
		}
		String sender = normalizeName(incoming.sender(), "Người dùng");
		String now = Instant.now().toString();
		ChatMessage notice = new ChatMessage(
				cleanRoomId, "Hệ thống", Role.SYSTEM, sender + " đã rời cuộc trò chuyện.", MessageType.LEAVE, now);

		saveMessage(cleanRoomId, notice);
		messagingTemplate.convertAndSend("/topic/rooms/" + cleanRoomId, notice);
	}

	@GetMapping("/api/rooms")
	public List<RoomSummary> listRooms() {
		return rooms.values().stream()
				.sorted(Comparator.comparing(RoomSummary::updatedAt).reversed())
				.toList();
	}

	@GetMapping("/api/rooms/{roomId}/messages")
	public ResponseEntity<List<ChatMessage>> getMessages(@PathVariable String roomId) {
		String cleanRoomId = validateRoomId(roomId);
		if (cleanRoomId == null) {
			return ResponseEntity.badRequest().build();
		}
		Deque<ChatMessage> deque = history.get(cleanRoomId);
		if (deque == null) {
			return ResponseEntity.ok(List.of());
		}
		synchronized (deque) {
			return ResponseEntity.ok(List.copyOf(deque));
		}
	}

	private void saveMessage(String roomId, ChatMessage message) {
		Deque<ChatMessage> deque = history.computeIfAbsent(roomId, key -> new ArrayDeque<>());
		synchronized (deque) {
			if (deque.size() >= MAX_HISTORY) {
				deque.removeFirst();
			}
			deque.addLast(message);
		}
	}

	private void broadcastRooms() {
		messagingTemplate.convertAndSend("/topic/rooms", listRooms());
	}

	private String validateRoomId(String roomId) {
		if (roomId == null) {
			return null;
		}
		String trimmed = roomId.trim();
		return SAFE_ROOM_ID.matcher(trimmed).matches() ? trimmed : null;
	}

	private String normalizeName(String raw, String fallback) {
		if (raw == null) {
			return fallback;
		}
		String trimmed = raw.trim();
		if (trimmed.isEmpty()) {
			return fallback;
		}
		return trimmed.length() > 40 ? trimmed.substring(0, 40) : trimmed;
	}
}
