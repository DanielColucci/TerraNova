package com.hoteleria.gestion_hoteles.ia.tools;

import com.hoteleria.gestion_hoteles.dto.EjecutivoResumen;
import com.hoteleria.gestion_hoteles.entity.Habitacion;
import com.hoteleria.gestion_hoteles.entity.Hotel;
import com.hoteleria.gestion_hoteles.entity.TipoHabitacion;
import com.hoteleria.gestion_hoteles.ia.dto.IaDtos.ConteoHotel;
import com.hoteleria.gestion_hoteles.ia.dto.IaDtos.HabitacionInfo;
import com.hoteleria.gestion_hoteles.ia.dto.IaDtos.TipoInfo;
import com.hoteleria.gestion_hoteles.ia.service.ToolAuditoria;
import com.hoteleria.gestion_hoteles.repository.TipoHabitacionRepository;
import com.hoteleria.gestion_hoteles.service.ConsultaService;
import com.hoteleria.gestion_hoteles.service.HabitacionService;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Tipos de habitación, habitaciones y conteos por hotel (solo lectura, con límites y resúmenes agregados). */
@Component
public class RoomInfoTool {

    private static final int LIMITE_HABITACIONES = 15;
    private static final int LIMITE_CATALOGO = 20;

    private final HabitacionService habitacionService;
    private final ConsultaService consultaService;
    private final TipoHabitacionRepository tipoRepository;
    private final ToolAuditoria auditoria;

    public RoomInfoTool(HabitacionService habitacionService,
                        ConsultaService consultaService,
                        TipoHabitacionRepository tipoRepository,
                        ToolAuditoria auditoria) {
        this.habitacionService = habitacionService;
        this.consultaService = consultaService;
        this.tipoRepository = tipoRepository;
        this.auditoria = auditoria;
    }

    @Tool(description = """
            Consulta los tipos de habitación que ofrece la cadena: nombre, capacidad en personas, descripción,
            precio base por noche y cuántas habitaciones usan cada tipo.
            Úsala cuando pregunten qué tipos o categorías de habitación existen, cuánto cuesta un tipo,
            qué capacidad tiene o qué incluye. Para un tipo concreto envía su nombre; vacío para listarlos todos.
            """)
    public Map<String, Object> consultarTiposHabitacion(
            @ToolParam(description = "Nombre del tipo (ej. 'Suite', 'Doble'). Vacío para listar todos.", required = false)
            String nombreTipo) {

        auditoria.registrar("consultarTiposHabitacion", "nombreTipo=" + nombreTipo);
        List<TipoHabitacion> todos = tipoRepository.findAllByOrderByNombreAsc();
        Map<String, Long> conteoPorTipo = new HashMap<>();
        for (EjecutivoResumen.FilaTipo f : consultaService.ejecutivo().getTipos()) {
            conteoPorTipo.put(f.getTipo(), f.getTotal());
        }

        List<TipoInfo> filtrados = todos.stream()
                .filter(t -> Filtros.vacio(nombreTipo) || Filtros.coincide(t.getNombre(), nombreTipo, Filtros.IGNORAR_TIPO))
                .map(t -> new TipoInfo(t.getIdTipo(), t.getNombre(), t.getCapacidad(), t.getDescripcion(),
                        t.getPrecioBase(), conteoPorTipo.getOrDefault(t.getNombre(), 0L)))
                .toList();

        List<TipoInfo> visibles = filtrados.size() > LIMITE_CATALOGO ? filtrados.subList(0, LIMITE_CATALOGO) : filtrados;
        String registrados = String.join(", ", todos.stream().limit(LIMITE_CATALOGO).map(TipoHabitacion::getNombre).toList());
        Map<String, Object> r = Filtros.respuesta(visibles,
                "No se encontró ese tipo de habitación. Tipos registrados: " + registrados + ".");
        r.put("total", filtrados.size());
        if (filtrados.size() > LIMITE_CATALOGO) {
            r.put("mostrando", visibles.size());
            r.put("nota", "Mostrando " + visibles.size() + " de " + filtrados.size() + " tipos de habitación.");
        }
        return r;
    }

    @Tool(description = """
            Lista habitaciones concretas (máximo 15 resultados más conteo total y resumen por estado) con su hotel,
            número, piso, tipo, capacidad, precio base y estado (Disponible, Ocupada o Mantenimiento).
            Puede filtrarse por hotel, por tipo y por estado. Si no se envía ningún filtro devuelve el resumen agregado
            por hotel y tipo (sin volcar miles de filas).
            Úsala para «qué habitaciones tiene el Hotel Centro», «cuáles están ocupadas», «en mantenimiento» o «Suite».
            Para saber CUÁNTAS habitaciones hay por hotel usa contarHabitacionesPorHotel.
            Para buscar habitaciones disponibles con presupuesto, ciudad o fechas usa buscarHabitacionesDisponibles.
            """)
    public Map<String, Object> consultarHabitaciones(
            @ToolParam(description = "Nombre o parte del nombre del hotel (ej. 'Ejecutivo'). Vacío para todos.", required = false)
            String hotel,
            @ToolParam(description = "Nombre del tipo de habitación (ej. 'Doble'). Vacío para todos.", required = false)
            String tipo,
            @ToolParam(description = "Estado: Disponible, Ocupada o Mantenimiento. Vacío para todos.", required = false)
            String estado) {

        auditoria.registrar("consultarHabitaciones", "hotel=" + hotel + ", tipo=" + tipo + ", estado=" + estado);

        String estadoFiltro = null;
        if (!Filtros.vacio(estado)) {
            estadoFiltro = Filtros.estadoOficial(estado);
            if (estadoFiltro == null) {
                return Filtros.error("Estado no permitido: '" + estado + "'. Los estados válidos son Disponible, Ocupada y Mantenimiento.");
            }
        }

        // Sin ningún filtro: devolver resumen agregado SQL en lugar de cargar toda la tabla de habitaciones
        if (Filtros.vacio(hotel) && Filtros.vacio(tipo) && estadoFiltro == null) {
            EjecutivoResumen ej = consultaService.ejecutivo();
            List<ConteoHotel> porHotel = ej.getHoteles().stream()
                    .limit(LIMITE_HABITACIONES)
                    .map(f -> new ConteoHotel(f.getHotel(), f.getCiudad(), f.isActivo(),
                            f.getTotal(), f.getDisponibles(), f.getOcupadas(), f.getMantenimiento()))
                    .toList();
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("total", ej.getTotal());
            r.put("disponibles", ej.getDisponibles());
            r.put("ocupadas", ej.getOcupadas());
            r.put("mantenimiento", ej.getMantenimiento());
            r.put("porHotel", porHotel);
            r.put("nota", "Consulta sin filtros: se devuelve el resumen agregado para no listar todas las habitaciones. "
                    + "Indica hotel, tipo o estado si necesitas ver hasta " + LIMITE_HABITACIONES + " habitaciones concretas.");
            return r;
        }

        List<Hotel> hotelesCoinciden = List.of();
        if (!Filtros.vacio(hotel)) {
            List<Hotel> sedes = consultaService.sedes();
            hotelesCoinciden = sedes.stream()
                    .filter(h -> Filtros.coincide(h.getNombre(), hotel, Filtros.IGNORAR_HOTEL))
                    .toList();
            if (hotelesCoinciden.isEmpty()) {
                return Filtros.error("No se encontró ningún hotel llamado '" + hotel + "'. Hoteles registrados: "
                        + String.join(", ", sedes.stream().limit(LIMITE_CATALOGO).map(Hotel::getNombre).toList()) + ".");
            }
        }

        List<TipoHabitacion> tiposCoinciden = List.of();
        if (!Filtros.vacio(tipo)) {
            List<TipoHabitacion> todosTipos = tipoRepository.findAllByOrderByNombreAsc();
            tiposCoinciden = todosTipos.stream()
                    .filter(t -> Filtros.coincide(t.getNombre(), tipo, Filtros.IGNORAR_TIPO))
                    .toList();
            if (tiposCoinciden.isEmpty()) {
                return Filtros.error("No se encontró el tipo de habitación '" + tipo + "'. Tipos registrados: "
                        + String.join(", ", todosTipos.stream().limit(LIMITE_CATALOGO).map(TipoHabitacion::getNombre).toList()) + ".");
            }
        }

        // Usar la consulta más acotada disponible en repositorio en lugar de traer toda la cadena
        List<Habitacion> origen;
        if (hotelesCoinciden.size() == 1) {
            origen = habitacionService.listarPorHotel(hotelesCoinciden.get(0).getIdHotel());
        } else if (tiposCoinciden.size() == 1 && hotelesCoinciden.isEmpty()) {
            origen = habitacionService.listarPorTipo(tiposCoinciden.get(0).getIdTipo());
        } else if (!hotelesCoinciden.isEmpty()) {
            origen = new ArrayList<>();
            for (Hotel h : hotelesCoinciden) {
                origen.addAll(habitacionService.listarPorHotel(h.getIdHotel()));
            }
        } else {
            origen = habitacionService.listar();
        }

        final String estadoBuscado = estadoFiltro;
        List<HabitacionInfo> visibles = new ArrayList<>(LIMITE_HABITACIONES);
        Map<String, Integer> resumenPorEstado = new LinkedHashMap<>();
        int totalCoincidentes = 0;

        for (Habitacion h : origen) {
            if (!Filtros.vacio(hotel) && !Filtros.coincide(h.getHotel().getNombre(), hotel, Filtros.IGNORAR_HOTEL)) {
                continue;
            }
            if (!Filtros.vacio(tipo) && !Filtros.coincide(h.getTipo().getNombre(), tipo, Filtros.IGNORAR_TIPO)) {
                continue;
            }
            String est = h.getEstado().name();
            if (estadoBuscado != null && !est.equals(estadoBuscado)) {
                continue;
            }
            totalCoincidentes++;
            resumenPorEstado.merge(est, 1, Integer::sum);
            if (visibles.size() < LIMITE_HABITACIONES) {
                visibles.add(aInfo(h));
            }
        }

        Map<String, Object> r = Filtros.respuesta(visibles, "No hay habitaciones que cumplan esos filtros.");
        r.put("total", totalCoincidentes);
        r.put("mostrando", visibles.size());
        if (!resumenPorEstado.isEmpty()) {
            r.put("resumenPorEstado", resumenPorEstado);
        }
        if (totalCoincidentes > LIMITE_HABITACIONES) {
            r.put("nota", "Mostrando " + visibles.size() + " de " + totalCoincidentes
                    + " resultados. Refina con hotel, tipo o estado si necesitas ver otras habitaciones.");
        }
        return r;
    }

    @Tool(description = """
            Cuenta las habitaciones de cada hotel: total, disponibles, ocupadas y en mantenimiento, indicando si
            el hotel está activo. Úsala para «cuántas habitaciones tiene cada hotel», «cuántas disponibles hay por hotel»,
            «cuántas están ocupadas» o «cuántas están en mantenimiento». Para un hotel concreto envía su nombre.
            """)
    public Map<String, Object> contarHabitacionesPorHotel(
            @ToolParam(description = "Nombre o parte del nombre del hotel. Vacío para todos los hoteles.", required = false)
            String hotel) {

        auditoria.registrar("contarHabitacionesPorHotel", "hotel=" + hotel);
        List<EjecutivoResumen.FilaHotel> filas = consultaService.ejecutivo().getHoteles();
        List<ConteoHotel> filtrados = filas.stream()
                .filter(f -> Filtros.vacio(hotel) || Filtros.coincide(f.getHotel(), hotel, Filtros.IGNORAR_HOTEL))
                .map(f -> new ConteoHotel(f.getHotel(), f.getCiudad(), f.isActivo(), f.getTotal(),
                        f.getDisponibles(), f.getOcupadas(), f.getMantenimiento()))
                .toList();
        List<ConteoHotel> visibles = filtrados.size() > LIMITE_CATALOGO ? filtrados.subList(0, LIMITE_CATALOGO) : filtrados;
        Map<String, Object> r = Filtros.respuesta(visibles, "No se encontró ningún hotel con ese nombre. Hoteles registrados: "
                + String.join(", ", filas.stream().limit(LIMITE_CATALOGO).map(EjecutivoResumen.FilaHotel::getHotel).toList()) + ".");
        r.put("total", filtrados.size());
        if (filtrados.size() > LIMITE_CATALOGO) {
            r.put("mostrando", visibles.size());
            r.put("nota", "Mostrando " + visibles.size() + " de " + filtrados.size() + " hoteles.");
        }
        return r;
    }

    private HabitacionInfo aInfo(Habitacion h) {
        return new HabitacionInfo(h.getIdHabitacion(), h.getHotel().getNombre(),
                Boolean.TRUE.equals(h.getHotel().getActivo()), h.getNumero(), h.getPiso(),
                h.getTipo().getNombre(), h.getTipo().getCapacidad(), h.getTipo().getPrecioBase(),
                h.getEstado().name());
    }
}
