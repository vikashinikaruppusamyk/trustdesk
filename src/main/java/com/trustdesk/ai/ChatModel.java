package com.trustdesk.ai;

/**
 * The only door to a language model. Services depend on this interface, so tests and key-free demos swap
 * in {@link MockChatModel} without touching business logic.
 */
public interface ChatModel {

    ChatResult complete(ChatRequest request);

    String providerName();

    String modelName();
}
