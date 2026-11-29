package com.hoteleria.gestion_hoteles.controller;

import com.hoteleria.gestion_hoteles.entity.EstadoHabitacion;
import com.hoteleria.gestion_hoteles.entity.EstadoReservacion;
import com.hoteleria.gestion_hoteles.entity.Habitacion;
import com.hoteleria.gestion_hoteles.entity.Reservacion;
import com.hoteleria.gestion_hoteles.entity.TipoHabitacion;
import com.hoteleria.gestion_hoteles.exception.ReglaNegocioException;
import com.hoteleria.gestion_hoteles.seguridad.Seguridad;
import com.hoteleria.gestion_hoteles.seguridad.UsuarioActual;
import com.hoteleria.gestion_hoteles.service.HabitacionService;
import com.hoteleria.gestion_hoteles.service.HotelService;
import com.hoteleria.gestion_hoteles.service.PagoService;
import com.hoteleria.gestion_hoteles.service.ReservacionService;
import com.hoteleria.gestion_hoteles.service.TipoHabitacionService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** API REST del USUARIO (huésped): portada / catálogo, disponibilidad y sus propias reservaciones. */
@RestController
@RequestMapping("/api/usuario")
public class UsuarioWebController {

    private static final int LIMITE_DISPONIBILIDAD = 100;

    public record TarjetaTipo(Long idTipo, String nombre, String descripcion, int capacidad,
                              BigDecimal precio, String imagen) { }

    /**
     * Petición de reservación manual del huésped.
     * No recibe idUsuario, nombre, correo ni monto total: el titular se toma siempre del JWT y el costo se calcula en backend.
     */
    public record NuevaReservacionUsuarioRequest(
            Long idHotel,
            Long idHabitacion,
            String fechaEntrada,
            String fechaSalida,
            Integer adultos,
            Integer ninos,
            String telefono,
            String ciudadProcedencia) { }

    private final TipoHabitacionService tipoService;
    private final HotelService hotelService;
    private final HabitacionService habitacionService;
    private final ReservacionService reservacionService;
    private final PagoService pagoService;

    public UsuarioWebController(TipoHabitacionService tipoService,
                                HotelService hotelService,
                                HabitacionService habitacionService,
                                ReservacionService reservacionService,
                                PagoService pagoService) {
        this.tipoService = tipoService;
        this.hotelService = hotelService;
        this.habitacionService = habitacionService;
        this.reservacionService = reservacionService;
        this.pagoService = pagoService;
    }

    @GetMapping("/inicio")
    public Map<String, Object> inicio() {
        Set<String> usadas = new HashSet<>();
        List<TarjetaTipo> tarjetas = new ArrayList<>();
        for (TipoHabitacion t : tipoService.listar()) {
            tarjetas.add(new TarjetaTipo(t.getIdTipo(), t.getNombre(), t.getDescripcion(),
                    t.getCapacidad(), t.getPrecioBase(), imagenDe(t, usadas)));
        }
        Long yo = Seguridad.actual().orElseThrow().id();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("tipos", tarjetas);
        m.put("hoteles", hotelService.listarActivos().stream().map(ApiMapper::hotel).toList());
        m.put("misReservaciones", reservacionService.listarDeUsuario(yo).stream().limit(3).map(ApiMapper::reservacion).toList());
        return m;
    }

    /** Catálogo inicial y datos del titular autenticado (JWT) para el formulario de reservación manual. */
    @GetMapping("/opciones-reserva")
    public Map<String, Object> opcionesReserva() {
        UsuarioActual yo = Seguridad.actual().orElseThrow();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("hoteles", hotelService.listarActivos().stream().map(ApiMapper::hotel).toList());
        m.put("tipos", tipoService.listar().stream().map(ApiMapper::tipo).toList());
        m.put("hoy", LocalDate.now().toString());
        m.put("maxNoches", ReservacionService.MAX_NOCHES);
        m.put("minutosRetencion", pagoService.getMinutosRetencion());
        m.put("usuario", Map.of("nombre", yo.nombre(), "correo", yo.correo()));
        return m;
    }

    /** Consulta disponibilidad real de habitaciones para un rango de fechas, hotel, tipo y número de huéspedes. */
    @GetMapping("/disponibilidad")
    public Map<String, Object> disponibilidad(
            @RequestParam(required = false) Long idHotel,
            @RequestParam(required = false) Long idTipo,
            @RequestParam String fechaEntrada,
            @RequestParam String fechaSalida,
            @RequestParam(defaultValue = "1") Integer personas) {

        LocalDate entrada = parsearFecha(fechaEntrada, "fecha de entrada (check-in)");
        LocalDate salida = parsearFecha(fechaSalida, "fecha de salida (check-out)");
        validarRangoFechas(entrada, salida);
        if (personas == null || personas < 1) {
            throw new ReglaNegocioException("personas", "El número de huéspedes debe ser mayor a 0.");
        }

        // Libera primero cualquier retención Pendiente_Pago vencida para mostrar disponibilidad real
        pagoService.liberarVencidas();

        long noches = ChronoUnit.DAYS.between(entrada, salida);
        List<Habitacion> libres = reservacionService.habitacionesLibres(idHotel, idTipo, personas, entrada, salida);
        List<Map<String, Object>> habitaciones = libres.stream()
                .limit(LIMITE_DISPONIBILIDAD)
                .map(ha -> {
                    Map<String, Object> item = ApiMapper.habitacion(ha);
                    item.put("noches", noches);
                    item.put("totalEstimado", ha.getTipo().getPrecioBase().multiply(BigDecimal.valueOf(noches)));
                    return item;
                })
                .toList();

        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("noches", noches);
        resp.put("totalDisponibles", libres.size());
        resp.put("habitaciones", habitaciones);
        return resp;
    }

    @GetMapping("/mis-reservaciones")
    public List<Map<String, Object>> misReservaciones() {
        Long id = Seguridad.actual().orElseThrow().id();
        return reservacionService.listarDeUsuario(id).stream().map(ApiMapper::reservacion).toList();
    }

    /**
     * Crea una reservación manual a nombre del USUARIO autenticado.
     * Ignora cualquier titular/usuario/total enviado por el cliente: el titular sale del JWT, el monto se calcula en
     * backend y la reservación entra al flujo de pago simulado (Pendiente_Pago con retención temporal).
     */
    @PostMapping("/mis-reservaciones")
    public ResponseEntity<Map<String, Object>> crearPropia(@RequestBody(required = false) NuevaReservacionUsuarioRequest req) {
        if (req == null) {
            throw new ReglaNegocioException("Debes enviar los datos de la reservación.");
        }
        UsuarioActual yo = Seguridad.actual().orElseThrow();

        if (req.idHabitacion() == null) {
            throw new ReglaNegocioException("idHabitacion", "Selecciona una habitación disponible.");
        }
        LocalDate entrada = parsearFecha(req.fechaEntrada(), "fecha de entrada (check-in)");
        LocalDate salida = parsearFecha(req.fechaSalida(), "fecha de salida (check-out)");
        validarRangoFechas(entrada, salida);

        if (req.adultos() == null || req.adultos() < 1) {
            throw new ReglaNegocioException("adultos", "Debe haber al menos 1 huésped adulto.");
        }
        int ninos = req.ninos() == null ? 0 : req.ninos();
        if (ninos < 0) {
            throw new ReglaNegocioException("ninos", "El número de niños no puede ser negativo.");
        }
        int totalHuespedes = req.adultos() + ninos;
        if (req.telefono() == null || req.telefono().isBlank()) {
            throw new ReglaNegocioException("telefono", "El teléfono de contacto es obligatorio (10 dígitos).");
        }
        reservacionService.validarHuesped(yo.nombre(), req.telefono(), yo.correo());

        Habitacion hab = habitacionService.buscar(req.idHabitacion());
        if (req.idHotel() != null && !req.idHotel().equals(hab.getHotel().getIdHotel())) {
            throw new ReglaNegocioException("idHabitacion", "La habitación seleccionada no pertenece al hotel elegido.");
        }
        if (!Boolean.TRUE.equals(hab.getHotel().getActivo())) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(Map.of("error", "El hotel «" + hab.getHotel().getNombre() + "» no está disponible para reservaciones."));
        }
        if (hab.getEstado() == EstadoHabitacion.Mantenimiento) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(Map.of("error", "La habitación " + hab.getNumero() + " está en mantenimiento y no se puede reservar."));
        }
        int capacidad = hab.getTipo().getCapacidad();
        if (totalHuespedes > capacidad) {
            throw new ReglaNegocioException("adultos", "La habitación " + hab.getNumero() + " (" + hab.getTipo().getNombre()
                    + ") admite máximo " + capacidad + " personas y solicitaste " + totalHuespedes + ".");
        }

        // Libera primero cualquier retención vencida antes de verificar traslapes y crear
        pagoService.liberarVencidas();

        Reservacion creada;
        try {
            creada = reservacionService.crear(
                    hab.getIdHabitacion(),
                    yo.nombre(),
                    req.telefono(),
                    yo.correo(),
                    req.ciudadProcedencia(),
                    entrada,
                    salida,
                    req.adultos(),
                    ninos,
                    "WEB",
                    yo.id(),
                    true);
        } catch (ReglaNegocioException ex) {
            String msg = ex.getMessage() == null ? "" : ex.getMessage().toLowerCase(Locale.ROOT);
            if (msg.contains("no está libre") || msg.contains("mantenimiento") || msg.contains("inactivo")) {
                return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", ex.getMessage()));
            }
            throw ex;
        }

        long minutos = pagoService.getMinutosRetencion();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("mensaje", "Reservación #" + creada.getIdReservacion() + " creada. La habitación queda retenida "
                + minutos + " minutos para que completes tu pago.");
        body.put("reservacion", ApiMapper.reservacion(creada));
        body.put("urlPago", "/pago?folio=" + creada.getIdReservacion());
        body.put("minutosRetencion", minutos);
        return ResponseEntity.status(HttpStatus.CREATED).body(body);
    }

    /** Cancelar una reservación PROPIA (el servidor valida el dueño). */
    @PostMapping("/mis-reservaciones/{id}/cancelar")
    public Map<String, Object> cancelar(@PathVariable Long id) {
        Reservacion r = reservacionService.buscar(id);
        Long yo = Seguridad.actual().orElseThrow().id();
        if (!yo.equals(r.getIdUsuario())) {
            throw new ReglaNegocioException("Esa reservación no está asociada a tu cuenta.");
        }
        if (r.getEstado() == EstadoReservacion.Cancelada) {
            throw new ReglaNegocioException("La reservación #" + id + " ya estaba cancelada.");
        }
        reservacionService.cancelar(id);
        return Map.of("mensaje", "Reservación #" + id + " cancelada.");
    }

    private LocalDate parsearFecha(String valor, String etiqueta) {
        if (valor == null || valor.isBlank()) {
            throw new ReglaNegocioException("La " + etiqueta + " es obligatoria.");
        }
        try {
            return LocalDate.parse(valor.trim());
        } catch (DateTimeParseException ex) {
            throw new ReglaNegocioException("La " + etiqueta + " no tiene un formato válido (usa AAAA-MM-DD).");
        }
    }

    private void validarRangoFechas(LocalDate entrada, LocalDate salida) {
        LocalDate hoy = LocalDate.now();
        if (entrada.isBefore(hoy)) {
            throw new ReglaNegocioException("fechaEntrada",
                    "La fecha de entrada no puede ser anterior a hoy (" + hoy + ").");
        }
        if (!salida.isAfter(entrada)) {
            throw new ReglaNegocioException("fechaSalida",
                    "La fecha de salida debe ser posterior a la fecha de entrada (mínimo 1 noche).");
        }
        long noches = ChronoUnit.DAYS.between(entrada, salida);
        if (noches > ReservacionService.MAX_NOCHES) {
            throw new ReglaNegocioException("fechaSalida",
                    "La estancia máxima es de " + ReservacionService.MAX_NOCHES + " noches (solicitaste " + noches + ").");
        }
    }

    private static final List<String> CATALOGO_IMAGENES = List.of(
            "/img/hab_suite.jpg", "/img/hab_familiar_tres.jpg", "/img/hab_estandar_doble.jpg",
            "/img/hab_familiar.jpg", "/img/habitacion_sencilla.jpg", "/img/habitacion_familiar.jpg");

    private String imagenDe(TipoHabitacion t, Set<String> usadas) {
        String n = Normalizer.normalize(t.getNombre(), Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
        String preferida = n.contains("suite") ? CATALOGO_IMAGENES.get(0)
                : (n.contains("famil") || t.getCapacidad() >= 4) ? CATALOGO_IMAGENES.get(1)
                : CATALOGO_IMAGENES.get(2);
        if (usadas.add(preferida)) { return preferida; }
        for (String img : CATALOGO_IMAGENES) {
            if (usadas.add(img)) { return img; }
        }
        return preferida;
    }
}
