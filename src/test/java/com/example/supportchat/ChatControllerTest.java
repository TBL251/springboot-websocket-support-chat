package com.example.supportchat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.util.List;

import com.example.supportchat.controller.ChatController;
import com.example.supportchat.model.ChatMessage;
import com.example.supportchat.model.ChatMessage.MessageType;
import com.example.supportchat.model.ChatMessage.Role;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.ResponseEntity;
import org.springframework.messaging.simp.SimpMessagingTemplate;

class ChatControllerTest {

	private SimpMessagingTemplate messagingTemplate;
	private ChatController controller;

	@BeforeEach
	void setUp() {
		messagingTemplate = mock(SimpMessagingTemplate.class);
		controller = new ChatController(messagingTemplate);
	}

	@Test
	void joinAndSendMessageUpdatesRoomsAndHistory() {
		controller.joinRoom("kh-101", new ChatMessage("kh-101", "An", Role.CUSTOMER, "", MessageType.JOIN, null));
		controller.sendMessage("kh-101", new ChatMessage("kh-101", "An", Role.CUSTOMER, "Can ho tro don hang", MessageType.CHAT, null));

		List<ChatController.RoomSummary> rooms = controller.listRooms();
		assertEquals(1, rooms.size());
		assertEquals("kh-101", rooms.get(0).roomId());
		assertEquals("An", rooms.get(0).customerName());
		assertEquals("Can ho tro don hang", rooms.get(0).lastMessage());

		ResponseEntity<List<ChatMessage>> response = controller.getMessages("kh-101");
		assertEquals(200, response.getStatusCode().value());
		assertEquals(2, response.getBody().size());
		assertEquals(MessageType.JOIN, response.getBody().get(0).type());
		assertEquals("Can ho tro don hang", response.getBody().get(1).content());
	}

	@Test
	void blankMessageIsIgnoredAndInvalidRoomIsRejected() {
		controller.sendMessage("kh-101", new ChatMessage("kh-101", "An", Role.CUSTOMER, "   ", MessageType.CHAT, null));
		assertTrue(controller.listRooms().isEmpty());
		verify(messagingTemplate, never()).convertAndSend(eq("/topic/rooms/kh-101"), org.mockito.ArgumentMatchers.any(ChatMessage.class));

		assertEquals(400, controller.getMessages("bad room!").getStatusCode().value());
	}

	@Test
	void sendMessageBroadcastsToRoomTopic() {
		controller.sendMessage("kh-202", new ChatMessage("kh-202", "NV1", Role.SUPPORT, "Chao ban", MessageType.CHAT, null));

		ArgumentCaptor<ChatMessage> captor = ArgumentCaptor.forClass(ChatMessage.class);
		verify(messagingTemplate).convertAndSend(eq("/topic/rooms/kh-202"), captor.capture());
		assertEquals(Role.SUPPORT, captor.getValue().role());
		assertEquals("Chao ban", captor.getValue().content());
	}
}
