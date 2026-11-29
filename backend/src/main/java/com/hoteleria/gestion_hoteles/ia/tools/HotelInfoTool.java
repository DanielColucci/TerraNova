package com.hoteleria.gestion_hoteles.ia.tools;

import com.hoteleria.gestion_hoteles.dto.EjecutivoResumen;
import com.hoteleria.gestion_hoteles.entity.Hotel;
import com.hoteleria.gestion_hoteles.ia.dto.IaDtos.HotelInfo;
import com.hoteleria.gestion_hoteles.ia.service.ToolAuditoria;
import com.hoteleria.gestion_hoteles.service.ConsultaService;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Catálogo de hoteles (solo lectura, con conteos agregados sin cargar habitaciones en memoria). */
@Component
public class HotelInfoTool {

    private static final int LIMITE = 20;

    private final ConsultaService consultaService;
    private final ToolAuditoria auditoria;

    public HotelInfoTool(ConsultaService consultaService, ToolAuditoria auditoria) {
        this.consultaService = consultaService;
        this.auditoria = auditoria;
    }

    @Tool(description = """
            Consulta los hoteles registrados en la cadena TerraNova: id, nombre, dirección, ciudad, teléfono,
            correo, si está activo o inactivo y cuántas habitaciones tiene.
            Úsala cuando pregunten qué hoteles existen, por los datos de contacto o la ubicación de un hotel,
            si un hotel está activo o inactivo, o cuántas habitaciones tiene un hotel en total.
            Si dan el nombre de un hotel, envíalo en nombreHotel; si no, déjalo vacío para listar todos.
            """)
    public Map<String, Object> consultarHoteles(
            @ToolParam(description = "Nombre o parte del nombre del hotel (ej. 'Centro'). Vacío para listar todos.", required = false)
            String nombreHotel) {

        auditoria.registrar("consultarHoteles", "nombreHotel=" + nombreHotel);
        List<Hotel> todos = consultaService.sedes();
        Map<String, Long> conteoPorHotel = new HashMap<>();
        for (EjecutivoResumen.FilaHotel f : consultaService.ejecutivo().getHoteles()) {
            conteoPorHotel.put(f.getHotel(), f.getTotal());
        }

        List<HotelInfo> filtrados = todos.stream()
                .filter(h -> Filtros.vacio(nombreHotel) || Filtros.coincide(h.getNombre(), nombreHotel, Filtros.IGNORAR_HOTEL))
                .map(h -> new HotelInfo(h.getIdHotel(), h.getNombre(), h.getCiudad(), h.getDireccion(),
                        h.getTelefono(), h.getCorreo(), Boolean.TRUE.equals(h.getActivo()),
                        conteoPorHotel.getOrDefault(h.getNombre(), 0L)))
                .toList();

        List<HotelInfo> visibles = filtrados.size() > LIMITE ? filtrados.subList(0, LIMITE) : filtrados;
        String registrados = String.join(", ", todos.stream().limit(LIMITE).map(Hotel::getNombre).toList());
        Map<String, Object> r = Filtros.respuesta(visibles,
                "No se encontró ningún hotel con ese nombre. Hoteles registrados: " + registrados + ".");
        r.put("total", filtrados.size());
        if (filtrados.size() > LIMITE) {
            r.put("mostrando", visibles.size());
            r.put("nota", "Mostrando " + visibles.size() + " de " + filtrados.size() + " hoteles.");
        }
        return r;
    }
}
