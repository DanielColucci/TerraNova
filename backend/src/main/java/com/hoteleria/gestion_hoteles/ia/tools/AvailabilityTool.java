package com.hoteleria.gestion_hoteles.ia.tools;

import com.hoteleria.gestion_hoteles.dto.ResultadoBusqueda;
import com.hoteleria.gestion_hoteles.entity.Hotel;
import com.hoteleria.gestion_hoteles.entity.TipoHabitacion;
import com.hoteleria.gestion_hoteles.ia.dto.IaDtos.Disponible;
import com.hoteleria.gestion_hoteles.ia.dto.IaDtos.ResumenDisponibilidad;
import com.hoteleria.gestion_hoteles.ia.service.ToolAuditoria;
import com.hoteleria.gestion_hoteles.repository.TipoHabitacionRepository;
import com.hoteleria.gestion_hoteles.service.ConsultaService;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Historia de usuario 1: búsqueda avanzada de disponibilidad.
 * Reutiliza ConsultaService (misma consulta SQL que la pantalla /busqueda), devolviendo un resumen compacto
 * agrupado por hotel y tipo más un máximo acotado de habitaciones concretas para no saturar al modelo de IA.
 */
@Component
public class AvailabilityTool {

    private static final int LIMITE_HABITACIONES = 15;
    private static final int LIMITE_RESUMEN = 20;
    private static final int EJEMPLOS_POR_GRUPO = 4;

    private final ConsultaService consultaService;
    private final TipoHabitacionRepository tipoRepository;
    private final ToolAuditoria auditoria;

    public AvailabilityTool(ConsultaService consultaService,
                            TipoHabitacionRepository tipoRepository,
                            ToolAuditoria auditoria) {
        this.consultaService = consultaService;
        this.tipoRepository = tipoRepository;
        this.auditoria = auditoria;
    }

    @Tool(description = """
            Busca habitaciones DISPONIBLES (estado Disponible, solo hoteles activos) y las ordena por precio.
            Devuelve un resumen compacto agrupado por hotel y tipo (capacidad, precio por noche y cantidad disponible),
            y hasta 15 habitaciones concretas cuando se aplican filtros.
            Puede filtrar por ciudad, hotel, tipo de habitación, capacidad mínima de personas y precio máximo por noche.
            Si se indican fechaEntrada y fechaSalida (formato AAAA-MM-DD) calcula el total estimado (precio por noche x noches).
            IMPORTANTE: muestra lo libre AHORA (estado Disponible) y las fechas solo estiman el costo. Para reservar o
            validar fechas futuras usa las herramientas de reservaciones. Úsala para «quiero reservar una habitación»,
            «qué habitaciones hay disponibles», «habitaciones para 4 personas», «las más baratas» o «disponibles en Toluca».
            """)
    public Map<String, Object> buscarHabitacionesDisponibles(
            @ToolParam(description = "Ciudad (ej. 'Toluca', 'Ciudad de México'). Vacío para cualquiera.", required = false)
            String ciudad,
            @ToolParam(description = "Nombre o parte del nombre del hotel. Vacío para todos.", required = false)
            String hotel,
            @ToolParam(description = "Tipo de habitación (ej. 'Suite'). Vacío para todos.", required = false)
            String tipo,
            @ToolParam(description = "Capacidad mínima en personas (número entero). Omitir si no se indica.", required = false)
            Integer capacidadMinima,
            @ToolParam(description = "Precio máximo por noche en pesos. Omitir si no se indica.", required = false)
            Double precioMaximoPorNoche,
            @ToolParam(description = "Fecha de llegada AAAA-MM-DD. Omitir si no se indica.", required = false)
            String fechaEntrada,
            @ToolParam(description = "Fecha de salida AAAA-MM-DD (no se cobra esa noche). Omitir si no se indica.", required = false)
            String fechaSalida) {

        auditoria.registrar("buscarHabitacionesDisponibles", "ciudad=" + ciudad + ", hotel=" + hotel + ", tipo=" + tipo
                + ", capacidadMinima=" + capacidadMinima + ", precioMax=" + precioMaximoPorNoche
                + ", entrada=" + fechaEntrada + ", salida=" + fechaSalida);

        // --- Validación de fechas ---
        LocalDate entrada = null;
        LocalDate salida = null;
        boolean hayEntrada = !Filtros.vacio(fechaEntrada);
        boolean haySalida = !Filtros.vacio(fechaSalida);
        if (hayEntrada != haySalida) {
            return Filtros.error("Faltan datos: para estimar el total se necesitan la fecha de llegada y la de salida. "
                    + "Pide al usuario la fecha que falta (formato AAAA-MM-DD).");
        }
        if (hayEntrada) {
            try {
                entrada = Filtros.fecha(fechaEntrada, "fecha de llegada");
                salida = Filtros.fecha(fechaSalida, "fecha de salida");
            } catch (IllegalArgumentException e) {
                return Filtros.error(e.getMessage());
            }
            if (entrada.isBefore(LocalDate.now())) {
                return Filtros.error("La fecha de llegada no puede ser anterior a hoy (" + LocalDate.now() + ").");
            }
            if (!salida.isAfter(entrada)) {
                return Filtros.error("La fecha de salida debe ser posterior a la de llegada.");
            }
        }
        if (capacidadMinima != null && capacidadMinima < 0) {
            return Filtros.error("La capacidad mínima no puede ser negativa.");
        }
        if (precioMaximoPorNoche != null && precioMaximoPorNoche < 0) {
            return Filtros.error("El precio máximo no puede ser negativo.");
        }

        // --- Resolución de hotel y tipo por nombre (sin cargar colecciones de habitaciones) ---
        List<Long> idsHotel = new ArrayList<>();
        if (!Filtros.vacio(hotel)) {
            List<Hotel> hoteles = consultaService.sedes();
            hoteles.stream()
                    .filter(h -> Filtros.coincide(h.getNombre(), hotel, Filtros.IGNORAR_HOTEL))
                    .forEach(h -> idsHotel.add(h.getIdHotel()));
            if (idsHotel.isEmpty()) {
                return Filtros.error("No se encontró ningún hotel llamado '" + hotel + "'. Hoteles registrados: "
                        + String.join(", ", hoteles.stream().limit(20).map(Hotel::getNombre).toList()) + ".");
            }
        }
        Long idTipo = null;
        if (!Filtros.vacio(tipo)) {
            List<TipoHabitacion> todosTipos = tipoRepository.findAllByOrderByNombreAsc();
            List<TipoHabitacion> coinciden = todosTipos.stream()
                    .filter(t -> Filtros.coincide(t.getNombre(), tipo, Filtros.IGNORAR_TIPO))
                    .toList();
            if (coinciden.isEmpty()) {
                return Filtros.error("No se encontró el tipo de habitación '" + tipo + "'. Tipos registrados: "
                        + String.join(", ", todosTipos.stream().limit(20).map(TipoHabitacion::getNombre).toList()) + ".");
            }
            idTipo = coinciden.get(0).getIdTipo();
        }

        String ciudadFiltro = Filtros.vacio(ciudad) ? null : ciudad.trim();
        BigDecimal precioMax = precioMaximoPorNoche == null ? null : BigDecimal.valueOf(precioMaximoPorNoche);

        // --- Misma consulta SQL de la pantalla de búsqueda (una vez por hotel coincidente) ---
        List<ResultadoBusqueda> encontrados = new ArrayList<>();
        if (idsHotel.isEmpty()) {
            encontrados.addAll(consultaService.buscarDisponibilidad(ciudadFiltro, null, idTipo,
                    capacidadMinima, precioMax, entrada, salida));
        } else {
            for (Long id : idsHotel) {
                encontrados.addAll(consultaService.buscarDisponibilidad(ciudadFiltro, id, idTipo,
                        capacidadMinima, precioMax, entrada, salida));
            }
            encontrados.sort(Comparator.comparing(ResultadoBusqueda::getPrecio)
                    .thenComparing(ResultadoBusqueda::getHotel)
                    .thenComparing(ResultadoBusqueda::getHabitacion));
        }

        if (encontrados.isEmpty()) {
            return Filtros.respuesta(List.of(),
                    "No hay habitaciones disponibles con esos criterios. Sugiere ampliar los filtros.");
        }

        // --- Resumen compacto agrupado por hotel y tipo de habitación ---
        List<ResumenDisponibilidad> resumenTodos = agruparPorHotelYTipo(encontrados);
        List<ResumenDisponibilidad> resumenVisible = resumenTodos.size() > LIMITE_RESUMEN
                ? resumenTodos.subList(0, LIMITE_RESUMEN) : resumenTodos;

        boolean conFiltros = ciudadFiltro != null || !idsHotel.isEmpty() || idTipo != null
                || capacidadMinima != null || precioMax != null;

        Map<String, Object> r = new LinkedHashMap<>();
        r.put("total", encontrados.size());
        r.put("resumenPorHotelYTipo", resumenVisible);
        if (resumenTodos.size() > LIMITE_RESUMEN) {
            r.put("totalGrupos", resumenTodos.size());
            r.put("mostrandoGrupos", resumenVisible.size());
        }

        if (conFiltros || encontrados.size() <= LIMITE_HABITACIONES) {
            List<Disponible> detalle = encontrados.stream()
                    .limit(LIMITE_HABITACIONES)
                    .map(x -> new Disponible(x.getHotel(), x.getCiudad(), x.getHabitacion(), x.getPiso(),
                            x.getTipo(), x.getCapacidad(), x.getPrecio(), x.getTotalEstimado()))
                    .toList();
            r.put("mostrando", detalle.size());
            r.put("resultados", detalle);
            if (encontrados.size() > LIMITE_HABITACIONES) {
                r.put("nota", "Mostrando " + detalle.size() + " de " + encontrados.size()
                        + " habitaciones disponibles (más baratas primero), además del resumen agrupado por hotel y tipo.");
            }
        } else {
            r.put("nota", "Hay " + encontrados.size() + " habitaciones disponibles en total. Se devuelve el resumen "
                    + "agrupado por hotel y tipo con precios, capacidad y conteo disponible. Si el usuario quiere ver "
                    + "números de habitación concretos, filtra por hotel, ciudad, tipo o presupuesto.");
        }

        if (entrada != null) {
            r.put("noches", ChronoUnit.DAYS.between(entrada, salida));
        }
        return r;
    }

    private List<ResumenDisponibilidad> agruparPorHotelYTipo(List<ResultadoBusqueda> lista) {
        Map<String, Grupo> grupos = new LinkedHashMap<>();
        for (ResultadoBusqueda r : lista) {
            String clave = r.getHotel() + "||" + r.getTipo();
            Grupo g = grupos.computeIfAbsent(clave, k -> new Grupo(r));
            g.disponibles++;
            if (g.ejemplos.size() < EJEMPLOS_POR_GRUPO) {
                g.ejemplos.add(r.getHabitacion());
            }
        }
        return grupos.values().stream()
                .map(g -> new ResumenDisponibilidad(g.hotel, g.ciudad, g.tipo, g.capacidad,
                        g.precio, g.totalEstimado, g.disponibles, g.ejemplos))
                .toList();
    }

    private static final class Grupo {
        final String hotel;
        final String ciudad;
        final String tipo;
        final int capacidad;
        final BigDecimal precio;
        final BigDecimal totalEstimado;
        int disponibles;
        final List<String> ejemplos = new ArrayList<>();

        Grupo(ResultadoBusqueda r) {
            this.hotel = r.getHotel();
            this.ciudad = r.getCiudad();
            this.tipo = r.getTipo();
            this.capacidad = r.getCapacidad();
            this.precio = r.getPrecio();
            this.totalEstimado = r.getTotalEstimado();
        }
    }
}
