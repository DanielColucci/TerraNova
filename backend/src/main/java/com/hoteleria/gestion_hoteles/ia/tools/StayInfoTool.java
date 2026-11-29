package com.hoteleria.gestion_hoteles.ia.tools;

import com.hoteleria.gestion_hoteles.entity.Estancia;
import com.hoteleria.gestion_hoteles.ia.dto.IaDtos.CheckOutReciente;
import com.hoteleria.gestion_hoteles.ia.dto.IaDtos.EstanciaActiva;
import com.hoteleria.gestion_hoteles.ia.service.ToolAuditoria;
import com.hoteleria.gestion_hoteles.service.EstanciaService;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Historias 2 y 3 (check-in / check-out) en modo CONSULTA: huéspedes hospedados y últimos check-outs.
 * No registra ni modifica nada, NO expone datos personales y acota los resultados con métricas agregadas.
 */
@Component
public class StayInfoTool {

    private static final int LIMITE_ESTANCIAS = 15;
    private static final int LIMITE_HOTELES_RESUMEN = 15;
    private static final DateTimeFormatter FECHA_HORA = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final EstanciaService estanciaService;
    private final ToolAuditoria auditoria;

    public StayInfoTool(EstanciaService estanciaService, ToolAuditoria auditoria) {
        this.estanciaService = estanciaService;
        this.auditoria = auditoria;
    }

    @Tool(description = """
            Consulta las estancias EN CURSO (huéspedes hospedados ahora, ya hicieron check-in y todavía no check-out):
            devuelve conteo total, total de vencidas, desglose por hotel y un máximo de 15 registros detallados
            (hotel, habitación, tipo, número de huéspedes, fecha de entrada, salida prevista, vencida y precio por noche).
            No incluye nombres de huéspedes. Úsala para «quién está hospedado / cuántas estancias activas hay»,
            «qué habitaciones tienen check-out pendiente» o «qué estancias ya vencieron». Puede filtrarse por hotel y por vencidas.
            """)
    public Map<String, Object> consultarEstanciasActivas(
            @ToolParam(description = "Nombre o parte del nombre del hotel. Vacío para todos.", required = false)
            String hotel,
            @ToolParam(description = "Si es true devuelve únicamente las estancias con salida vencida.", required = false)
            Boolean soloVencidas) {

        auditoria.registrar("consultarEstanciasActivas", "hotel=" + hotel + ", soloVencidas=" + soloVencidas);
        boolean filtrarVencidas = Boolean.TRUE.equals(soloVencidas);

        List<EstanciaActiva> visibles = new ArrayList<>(LIMITE_ESTANCIAS);
        Map<String, Integer> conteoPorHotel = new LinkedHashMap<>();
        int total = 0;
        int totalVencidas = 0;

        for (Estancia e : estanciaService.activas()) {
            String nombreHotel = e.getHabitacion().getHotel().getNombre();
            if (!Filtros.vacio(hotel) && !Filtros.coincide(nombreHotel, hotel, Filtros.IGNORAR_HOTEL)) {
                continue;
            }
            boolean vencida = e.isVencida();
            if (filtrarVencidas && !vencida) {
                continue;
            }
            total++;
            if (vencida) {
                totalVencidas++;
            }
            if (conteoPorHotel.size() < LIMITE_HOTELES_RESUMEN || conteoPorHotel.containsKey(nombreHotel)) {
                conteoPorHotel.merge(nombreHotel, 1, Integer::sum);
            }
            if (visibles.size() < LIMITE_ESTANCIAS) {
                visibles.add(new EstanciaActiva(
                        nombreHotel,
                        e.getHabitacion().getNumero(),
                        e.getHabitacion().getTipo().getNombre(),
                        e.getNumHuespedes() == null ? 0 : e.getNumHuespedes(),
                        e.getFechaEntrada() == null ? "" : e.getFechaEntrada().format(FECHA_HORA),
                        e.getFechaSalidaPrevista() == null ? "" : e.getFechaSalidaPrevista().toString(),
                        vencida,
                        e.getPrecioNoche()));
            }
        }

        Map<String, Object> r = Filtros.respuesta(visibles, "No hay estancias en curso con esos criterios.");
        r.put("total", total);
        r.put("mostrando", visibles.size());
        r.put("totalVencidas", totalVencidas);
        if (!conteoPorHotel.isEmpty()) {
            r.put("porHotel", conteoPorHotel);
        }
        if (total > LIMITE_ESTANCIAS) {
            r.put("nota", "Mostrando " + visibles.size() + " de " + total
                    + " estancias activas (ordenadas por salida más próxima). Filtra por hotel o soloVencidas=true para acotar.");
        }
        return r;
    }

    @Tool(description = """
            Lista los últimos check-outs realizados (estancias ya cerradas): hotel, habitación, tipo, noches cobradas,
            total, método de pago y fecha de salida. No incluye nombres de huéspedes.
            Úsala para «cuáles fueron los últimos check-outs», «cuánto se cobró en las últimas salidas»
            o «cómo pagaron». Muestra como máximo los 8 más recientes y puede filtrarse por hotel.
            """)
    public Map<String, Object> consultarCheckOutsRecientes(
            @ToolParam(description = "Nombre o parte del nombre del hotel. Vacío para todos.", required = false)
            String hotel) {
        auditoria.registrar("consultarCheckOutsRecientes", "hotel=" + hotel);
        List<CheckOutReciente> resultado = estanciaService.recientes().stream()
                .filter(e -> Filtros.vacio(hotel)
                        || Filtros.coincide(e.getHabitacion().getHotel().getNombre(), hotel, Filtros.IGNORAR_HOTEL))
                .map(this::aCheckOut)
                .toList();
        return Filtros.respuesta(resultado, "Todavía no se han registrado check-outs con esos criterios.");
    }

    private CheckOutReciente aCheckOut(Estancia e) {
        return new CheckOutReciente(
                e.getHabitacion().getHotel().getNombre(),
                e.getHabitacion().getNumero(),
                e.getHabitacion().getTipo().getNombre(),
                e.getNoches() == null ? 0 : e.getNoches(),
                e.getTotal() == null ? BigDecimal.ZERO : e.getTotal(),
                e.getMetodoPago() == null ? "Sin dato" : e.getMetodoPago().name(),
                e.getFechaSalidaReal() == null ? "" : e.getFechaSalidaReal().format(FECHA_HORA));
    }
}
