package com.hoteleria.gestion_hoteles.ia.config;

import com.google.genai.Client;
import com.google.genai.types.HttpOptions;
import com.google.genai.types.HttpRetryOptions;
import com.hoteleria.gestion_hoteles.ia.tools.AvailabilityTool;
import com.hoteleria.gestion_hoteles.ia.tools.ExecutiveStatsTool;
import com.hoteleria.gestion_hoteles.ia.tools.GerenteInformeTool;
import com.hoteleria.gestion_hoteles.ia.tools.HotelInfoTool;
import com.hoteleria.gestion_hoteles.ia.tools.ReservationTool;
import com.hoteleria.gestion_hoteles.ia.tools.RoomInfoTool;
import com.hoteleria.gestion_hoteles.ia.tools.StayInfoTool;
import com.hoteleria.gestion_hoteles.ia.tools.UsuarioReservationTool;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.MessageChatMemoryAdvisor;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.google.genai.GoogleGenAiChatModel;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Un ChatClient por proveedor (Groq vía OpenAI-compatible y Gemini), ambos con las mismas Tools por rol
 * y la misma memoria de chat persistente (MessageChatMemoryAdvisor).
 * También personaliza el cliente HTTP de Gemini con timeout corto y sin múltiples reintentos largos
 * para que el respaldo automático responda en pocos segundos si un proveedor se satura.
 */
@Configuration
public class AiConfig {

    /**
     * Cliente HTTP de Gemini con timeout acotado (25 s por defecto) y 1 solo intento (sin reintentos internos
     * de hasta 60 s ante 429/503), ya que HotelAssistantService maneja el respaldo automático inmediato.
     */
    @Bean
    public Client googleGenAiClient(
            @Value("${spring.ai.google.genai.api-key:sin-configurar}") String apiKey,
            @Value("${app.ia.timeout-ms:25000}") int timeoutMs) {
        HttpOptions httpOptions = HttpOptions.builder()
                .timeout(timeoutMs)
                .retryOptions(HttpRetryOptions.builder().attempts(1).build())
                .build();
        return Client.builder()
                .apiKey(apiKey)
                .httpOptions(httpOptions)
                .build();
    }

    @Bean("groqClient")
    public ChatClient groqClient(OpenAiChatModel chatModel, ChatMemory chatMemory,
                                 HotelInfoTool hotelInfoTool, RoomInfoTool roomInfoTool,
                                 AvailabilityTool availabilityTool, StayInfoTool stayInfoTool,
                                 ExecutiveStatsTool executiveStatsTool, ReservationTool reservationTool) {
        return ChatClient.builder(chatModel)
                .defaultTools(hotelInfoTool, roomInfoTool, availabilityTool, stayInfoTool, executiveStatsTool, reservationTool)
                .defaultAdvisors(MessageChatMemoryAdvisor.builder(chatMemory).build())
                .build();
    }

    @Bean("geminiClient")
    public ChatClient geminiClient(GoogleGenAiChatModel chatModel, ChatMemory chatMemory,
                                   HotelInfoTool hotelInfoTool, RoomInfoTool roomInfoTool,
                                   AvailabilityTool availabilityTool, StayInfoTool stayInfoTool,
                                   ExecutiveStatsTool executiveStatsTool, ReservationTool reservationTool) {
        return ChatClient.builder(chatModel)
                .defaultTools(hotelInfoTool, roomInfoTool, availabilityTool, stayInfoTool, executiveStatsTool, reservationTool)
                .defaultAdvisors(MessageChatMemoryAdvisor.builder(chatMemory).build())
                .build();
    }

    // ------------------------------------------------------------------
    // Clientes para el rol USUARIO: SOLO información pública (hoteles y disponibilidad libre) y sus propias
    // reservaciones. No reciben RoomInfoTool (ocupadas/mantenimiento), StayInfoTool ni ExecutiveStatsTool.
    // ------------------------------------------------------------------

    @Bean("groqUsuarioClient")
    public ChatClient groqUsuarioClient(OpenAiChatModel chatModel, ChatMemory chatMemory, HotelInfoTool hotelInfoTool,
                                        AvailabilityTool availabilityTool, UsuarioReservationTool usuarioReservationTool) {
        return ChatClient.builder(chatModel)
                .defaultTools(hotelInfoTool, availabilityTool, usuarioReservationTool)
                .defaultAdvisors(MessageChatMemoryAdvisor.builder(chatMemory).build())
                .build();
    }

    @Bean("geminiUsuarioClient")
    public ChatClient geminiUsuarioClient(GoogleGenAiChatModel chatModel, ChatMemory chatMemory, HotelInfoTool hotelInfoTool,
                                          AvailabilityTool availabilityTool, UsuarioReservationTool usuarioReservationTool) {
        return ChatClient.builder(chatModel)
                .defaultTools(hotelInfoTool, availabilityTool, usuarioReservationTool)
                .defaultAdvisors(MessageChatMemoryAdvisor.builder(chatMemory).build())
                .build();
    }

    // ------------------------------------------------------------------
    // Fase 6 · GERENTE: solo lectura de datos crudos (hoteles, dashboard ejecutivo e informes gerenciales).
    // Sin herramientas de reservación ni búsqueda de habitaciones para reservar.
    // RECEPCIONISTA: operación de mostrador (hoteles, habitaciones, disponibilidad, estancias y reservaciones).
    // ------------------------------------------------------------------

    @Bean("groqGerenteClient")
    public ChatClient groqGerenteClient(OpenAiChatModel chatModel, ChatMemory chatMemory, HotelInfoTool hotelInfoTool,
                                        ExecutiveStatsTool executiveStatsTool, GerenteInformeTool gerenteInformeTool) {
        return ChatClient.builder(chatModel)
                .defaultTools(hotelInfoTool, executiveStatsTool, gerenteInformeTool)
                .defaultAdvisors(MessageChatMemoryAdvisor.builder(chatMemory).build())
                .build();
    }

    @Bean("geminiGerenteClient")
    public ChatClient geminiGerenteClient(GoogleGenAiChatModel chatModel, ChatMemory chatMemory, HotelInfoTool hotelInfoTool,
                                          ExecutiveStatsTool executiveStatsTool, GerenteInformeTool gerenteInformeTool) {
        return ChatClient.builder(chatModel)
                .defaultTools(hotelInfoTool, executiveStatsTool, gerenteInformeTool)
                .defaultAdvisors(MessageChatMemoryAdvisor.builder(chatMemory).build())
                .build();
    }

    @Bean("groqRecepcionClient")
    public ChatClient groqRecepcionClient(OpenAiChatModel chatModel, ChatMemory chatMemory, HotelInfoTool hotelInfoTool,
                                          RoomInfoTool roomInfoTool, AvailabilityTool availabilityTool,
                                          StayInfoTool stayInfoTool, ReservationTool reservationTool) {
        return ChatClient.builder(chatModel)
                .defaultTools(hotelInfoTool, roomInfoTool, availabilityTool, stayInfoTool, reservationTool)
                .defaultAdvisors(MessageChatMemoryAdvisor.builder(chatMemory).build())
                .build();
    }

    @Bean("geminiRecepcionClient")
    public ChatClient geminiRecepcionClient(GoogleGenAiChatModel chatModel, ChatMemory chatMemory, HotelInfoTool hotelInfoTool,
                                            RoomInfoTool roomInfoTool, AvailabilityTool availabilityTool,
                                            StayInfoTool stayInfoTool, ReservationTool reservationTool) {
        return ChatClient.builder(chatModel)
                .defaultTools(hotelInfoTool, roomInfoTool, availabilityTool, stayInfoTool, reservationTool)
                .defaultAdvisors(MessageChatMemoryAdvisor.builder(chatMemory).build())
                .build();
    }
}
