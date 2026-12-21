package com.example.supportchat.model;

public record ChatMessage(
		String roomId,
		String sender,
		Role role,
		String content,
		MessageType type,
		String timestamp
) {
	public enum Role {
		CUSTOMER, SUPPORT, SYSTEM
	}

	public enum MessageType {
		JOIN, CHAT, LEAVE
	}
}
