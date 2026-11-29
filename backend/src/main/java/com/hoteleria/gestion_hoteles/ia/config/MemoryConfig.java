package com.hoteleria.gestion_hoteles.ia.config;

import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.memory.ChatMemoryRepository;
import org.springframework.ai.chat.memory.MessageWindowChatMemory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Memoria de conversación del asistente. Guarda los mensajes en MySQL (tabla SPRING_AI_CHAT_MEMORY) mediante el
 * ChatMemoryRepository JDBC de Spring AI, así que sobrevive al reinicio de la aplicación.
 * Ventana de 10 mensajes (5 preguntas + 5 respuestas): suficiente para mantener el contexto de una reservación
 * sin reenviar historiales grandes al modelo en cada turno.
 */
@Configuration
public class MemoryConfig {

    public static final int MAX_MENSAJES = 10;

    @Bean
    ChatMemory chatMemory(ChatMemoryRepository repository) {
        return MessageWindowChatMemory.builder()
                .chatMemoryRepository(repository)
                .maxMessages(MAX_MENSAJES)
                .build();
    }
}
