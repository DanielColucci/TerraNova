package com.hoteleria.gestion_hoteles.ia.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * DTOs compactos de solo lectura que reciben los modelos de IA desde las Tools.
 * Solo llevan campos esenciales (sin duplicar texto largo y sin datos personales de huéspedes).
 */
public final class IaDtos {

    private IaDtos() {
    }

    public record HotelInfo(Long id, String nombre, String ciudad, String direccion,
                            String telefono, String correo, boolean activo, long totalHabitaciones) {
    }

    public record TipoInfo(Long id, String nombre, int capacidad, String descripcion,
                           BigDecimal precioBase, long habitaciones) {
    }

    public record HabitacionInfo(Long id, String hotel, boolean hotelActivo, String numero, int piso,
                                 String tipo, int capacidad, BigDecimal precioBase, String estado) {
    }

    public record ConteoHotel(String hotel, String ciudad, boolean hotelActivo, long total,
                              long disponibles, long ocupadas, long mantenimiento) {
    }

    public record Disponible(String hotel, String ciudad, String habitacion, int piso, String tipo,
                             int capacidad, BigDecimal precioPorNoche, BigDecimal totalEstimado) {
    }

    public record ResumenDisponibilidad(String hotel, String ciudad, String tipo, int capacidad,
                                        BigDecimal precioPorNoche, BigDecimal totalEstimado,
                                        int disponibles, List<String> ejemplosHabitaciones) {
    }

    public record EstanciaActiva(String hotel, String habitacion, String tipo, int numHuespedes,
                                 String fechaEntrada, String salidaPrevista, boolean vencida,
                                 BigDecimal precioNoche) {
    }

    public record CheckOutReciente(String hotel, String habitacion, String tipo, int noches,
                                   BigDecimal total, String metodoPago, String fechaSalida) {
    }

    public record EjecutivoHotel(String hotel, String ciudad, boolean activo, long total, long disponibles,
                                 long ocupadas, long mantenimiento, int pctOcupacion,
                                 BigDecimal ingresoDiario, BigDecimal costoOportunidad) {
    }

    public record EjecutivoTipo(String tipo, int capacidad, BigDecimal precioBase, long total,
                                long ocupadas, long mantenimiento, int pctOcupacion) {
    }

    public record Ejecutivo(String alcance, long totalHabitaciones, long disponibles, long ocupadas,
                            long mantenimiento, int pctOcupacion, int pctDisponible, int pctMantenimiento,
                            BigDecimal ingresoDiario, BigDecimal costoOportunidad, BigDecimal ingresoPotencial,
                            int pctCostoOportunidad, BigDecimal ingresosDelMes, long estanciasActivas,
                            List<EjecutivoHotel> porHotel, List<EjecutivoTipo> porTipo) {
    }

    /** Reservación tal como la ve la IA: sin teléfono ni correo del huésped. */
    public record ReservacionInfo(Long folio, String hotel, String habitacion, String tipo, String huesped,
                                  String entrada, String salida, int noches, int adultos, int ninos,
                                  BigDecimal total, String estado, String registradaPor) {
    }
}
