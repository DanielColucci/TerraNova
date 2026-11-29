package com.hoteleria.gestion_hoteles.correo;

import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.SpringTemplateEngine;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Envío ASÍNCRONO de correos HTML con la identidad de TerraNova.
 * - Si app.mail.webhook-url está configurada (ej. puente Google Apps Script en Railway donde SMTP 587 está bloqueado),
 *   envía por POST HTTPS con seguimiento de redirecciones 302.
 * - Si app.mail.webhook-url está vacía (entorno local), usa JavaMailSender (SMTP).
 * Si el envío falla, solo se registra el error: el registro y el pago nunca se rompen.
 */
@Service
public class EmailService {

    private static final Logger log = LoggerFactory.getLogger(EmailService.class);

    public record Recibo(String correo, String nombre, Long folio, String hotel, String habitacion,
                         LocalDate entrada, LocalDate salida, int noches, BigDecimal total,
                         String marca, String ultimos4, String referencia, LocalDateTime fecha) { }

    private final JavaMailSender mailSender;
    private final SpringTemplateEngine plantillas;
    private final String remitente;
    private final String nombreRemitente;
    private final String frontendUrl;
    private final String webhookUrl;
    private final String webhookSecret;
    private final HttpClient httpClient;

    public EmailService(JavaMailSender mailSender, SpringTemplateEngine plantillas,
                        @Value("${app.mail.from}") String remitente,
                        @Value("${app.mail.nombre:TerraNova}") String nombreRemitente,
                        @Value("${app.frontend-url:${app.base-url:http://localhost:5500}}") String frontendUrl,
                        @Value("${app.mail.webhook-url:}") String webhookUrl,
                        @Value("${app.mail.webhook-secret:}") String webhookSecret) {
        this.mailSender = mailSender;
        this.plantillas = plantillas;
        this.remitente = remitente;
        this.nombreRemitente = nombreRemitente;
        this.frontendUrl = frontendUrl.endsWith("/") ? frontendUrl.substring(0, frontendUrl.length() - 1) : frontendUrl;
        this.webhookUrl = webhookUrl == null ? "" : webhookUrl.trim();
        this.webhookSecret = webhookSecret == null ? "" : webhookSecret.trim();
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(15))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    public String enlaceVerificacion(String token) {
        return frontendUrl + "/auth/verificar?token=" + token;
    }

    @Async
    public void enviarVerificacion(String nombre, String correo, String token) {
        Context ctx = new Context();
        ctx.setVariable("nombre", nombre);
        ctx.setVariable("enlace", enlaceVerificacion(token));
        enviar(correo, "Confirma tu correo · TerraNova", "email/verificacion", ctx);
    }

    @Async
    public void enviarRecibo(Recibo r) {
        Context ctx = new Context();
        ctx.setVariable("r", r);
        ctx.setVariable("enlace", frontendUrl + "/mis-reservaciones");
        enviar(r.correo(), "Recibo de pago · Reservación #" + r.folio() + " · TerraNova", "email/recibo", ctx);
    }

    private void enviar(String para, String asunto, String plantilla, Context ctx) {
        try {
            String html = plantillas.process(plantilla, ctx);
            if (!webhookUrl.isBlank()) {
                enviarPorWebhook(para, asunto, html);
            } else {
                enviarPorSmtp(para, asunto, html);
            }
        } catch (Exception e) {
            // No se propaga: el flujo que lo pidió ya terminó. Se ofrece «Reenviar correo» al usuario.
            log.error("[CORREO] no se pudo enviar '{}' a {}: {}", asunto, para, e.toString(), e);
        }
    }

    private void enviarPorWebhook(String para, String asunto, String html) throws Exception {
        String json = "{"
                + "\"secret\":" + jsonString(webhookSecret) + ","
                + "\"to\":" + jsonString(para) + ","
                + "\"subject\":" + jsonString(asunto) + ","
                + "\"html\":" + jsonString(html)
                + "}";
        HttpRequest req = HttpRequest.newBuilder(URI.create(webhookUrl))
                .timeout(Duration.ofSeconds(30))
                .header("Content-Type", "application/json; charset=UTF-8")
                .header("Accept", "application/json, text/plain, */*")
                .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (resp.statusCode() >= 200 && resp.statusCode() < 300) {
            log.info("[CORREO-WEBHOOK] HTTP {} al enviar '{}' a {} · respuesta: {}",
                    resp.statusCode(), asunto, para, resp.body());
        } else {
            log.error("[CORREO-WEBHOOK] HTTP {} al enviar '{}' a {} · respuesta: {}",
                    resp.statusCode(), asunto, para, resp.body());
        }
    }

    private void enviarPorSmtp(String para, String asunto, String html) throws Exception {
        MimeMessage msg = mailSender.createMimeMessage();
        MimeMessageHelper h = new MimeMessageHelper(msg, false, "UTF-8");
        h.setFrom(new InternetAddress(remitente, nombreRemitente, "UTF-8"));
        h.setTo(para);
        h.setSubject(asunto);
        h.setText(html, true);
        mailSender.send(msg);
        log.info("[CORREO-SMTP] enviado '{}' a {}", asunto, para);
    }

    private static String jsonString(String s) {
        if (s == null) {
            return "null";
        }
        StringBuilder sb = new StringBuilder(s.length() + 16);
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\b' -> sb.append("\\b");
                case '\f' -> sb.append("\\f");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        sb.append('"');
        return sb.toString();
    }
}
