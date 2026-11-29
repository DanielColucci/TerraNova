// Modal de reservación manual para el rol USUARIO (huésped), alternativa directa al asistente de IA.
// Autorrellena el titular desde la sesión/JWT, consulta disponibilidad real en vivo y enlaza al pago simulado.
(function () {
    'use strict';

    var catalogo = null;
    var modalInst = null;
    var habsActuales = [];
    var reqSeq = 0;
    var debounceTimer = null;
    var cargandoDisp = false;
    var enviando = false;
    var onCreadaCb = null;
    var hoyIso = fechaLocalIso(new Date());
    var maxNoches = 30;
    var minutosRetencion = 15;

    function fechaLocalIso(d) {
        var y = d.getFullYear();
        var m = String(d.getMonth() + 1).padStart(2, '0');
        var day = String(d.getDate()).padStart(2, '0');
        return y + '-' + m + '-' + day;
    }

    function sumarDias(iso, dias) {
        if (!iso || !/^\d{4}-\d{2}-\d{2}$/.test(iso)) { return ''; }
        var p = iso.split('-');
        var dt = new Date(Number(p[0]), Number(p[1]) - 1, Number(p[2]));
        dt.setDate(dt.getDate() + dias);
        return fechaLocalIso(dt);
    }

    function diffDias(entradaIso, salidaIso) {
        if (!entradaIso || !salidaIso) { return 0; }
        var pe = entradaIso.split('-');
        var ps = salidaIso.split('-');
        var e = new Date(Number(pe[0]), Number(pe[1]) - 1, Number(pe[2]));
        var s = new Date(Number(ps[0]), Number(ps[1]) - 1, Number(ps[2]));
        return Math.round((s - e) / 86400000);
    }

    function asegurarModal() {
        if (document.getElementById('modalReservaUsuario')) { return; }
        var wrap = document.createElement('div');
        wrap.className = 'modal fade';
        wrap.id = 'modalReservaUsuario';
        wrap.tabIndex = -1;
        wrap.setAttribute('aria-labelledby', 'modalReservaUsuarioTitulo');
        wrap.setAttribute('aria-hidden', 'true');
        wrap.innerHTML = ''
            + '<div class="modal-dialog modal-lg modal-dialog-centered modal-dialog-scrollable">'
            + '  <div class="modal-content border-0 shadow-lg">'
            + '    <div class="modal-header border-bottom">'
            + '      <div>'
            + '        <h5 class="modal-title fw-bold mb-0" id="modalReservaUsuarioTitulo"><i class="bi bi-calendar-plus me-2"></i>Reservar habitación</h5>'
            + '        <div class="small text-muted">Reserva directa en línea. Al confirmar pasarás al pago simulado.</div>'
            + '      </div>'
            + '      <button type="button" class="btn-close" data-bs-dismiss="modal" aria-label="Cerrar"></button>'
            + '    </div>'
            + '    <form id="formReservaUsuario" novalidate>'
            + '      <div class="modal-body p-4">'
            + '        <div class="alert flash flash-error d-none mb-3" id="ruError" role="alert"><i class="bi bi-x-octagon-fill"></i><div></div></div>'
            + '        <div class="mb-3 p-3 rounded-3 bg-light border">'
            + '          <div class="small fw-semibold text-uppercase text-muted mb-2"><i class="bi bi-person-check me-1"></i>Titular de la reservación (tomado de tu cuenta)</div>'
            + '          <div class="row g-2">'
            + '            <div class="col-md-6">'
            + '              <label class="form-label small mb-1" for="ruNombre">Nombre completo</label>'
            + '              <input class="form-control form-control-sm bg-white" id="ruNombre" readonly tabindex="-1">'
            + '            </div>'
            + '            <div class="col-md-6">'
            + '              <label class="form-label small mb-1" for="ruCorreo">Correo electrónico</label>'
            + '              <input class="form-control form-control-sm bg-white" id="ruCorreo" readonly tabindex="-1">'
            + '            </div>'
            + '            <div class="col-md-6">'
            + '              <label class="form-label small mb-1" for="ruTelefono">Teléfono de contacto (10 dígitos) <span class="text-danger">*</span></label>'
            + '              <input class="form-control form-control-sm" id="ruTelefono" inputmode="numeric" maxlength="10" placeholder="Ej. 7221234567" required>'
            + '              <div class="form-text small" id="ruTelAyuda">Solo números, 10 dígitos.</div>'
            + '            </div>'
            + '            <div class="col-md-6">'
            + '              <label class="form-label small mb-1" for="ruCiudad">Ciudad de procedencia <span class="text-muted">(opcional)</span></label>'
            + '              <input class="form-control form-control-sm" id="ruCiudad" maxlength="80" placeholder="Ej. Ciudad de México">'
            + '            </div>'
            + '          </div>'
            + '        </div>'
            + '        <div class="row g-3">'
            + '          <div class="col-md-6">'
            + '            <label class="form-label" for="ruHotel">Hotel / Sede <span class="text-danger">*</span></label>'
            + '            <select class="form-select" id="ruHotel" required><option value="">Cargando hoteles…</option></select>'
            + '          </div>'
            + '          <div class="col-md-6">'
            + '            <label class="form-label" for="ruTipo">Tipo de habitación <span class="text-muted small">(filtro opcional)</span></label>'
            + '            <select class="form-select" id="ruTipo"><option value="">Todos los tipos</option></select>'
            + '          </div>'
            + '          <div class="col-md-4">'
            + '            <label class="form-label" for="ruEntrada">Check-in (entrada) <span class="text-danger">*</span></label>'
            + '            <input type="date" class="form-control" id="ruEntrada" required>'
            + '          </div>'
            + '          <div class="col-md-4">'
            + '            <label class="form-label" for="ruSalida">Check-out (salida) <span class="text-danger">*</span></label>'
            + '            <input type="date" class="form-control" id="ruSalida" required>'
            + '          </div>'
            + '          <div class="col-6 col-md-2">'
            + '            <label class="form-label" for="ruAdultos">Adultos <span class="text-danger">*</span></label>'
            + '            <input type="number" class="form-control" id="ruAdultos" min="1" max="20" value="1" required>'
            + '          </div>'
            + '          <div class="col-6 col-md-2">'
            + '            <label class="form-label" for="ruNinos">Niños</label>'
            + '            <input type="number" class="form-control" id="ruNinos" min="0" max="20" value="0">'
            + '          </div>'
            + '          <div class="col-12">'
            + '            <div class="d-flex justify-content-between align-items-center mb-1">'
            + '              <label class="form-label mb-0" for="ruHabitacion">Habitación disponible <span class="text-danger">*</span></label>'
            + '              <span class="small text-muted" id="ruDispEstado"></span>'
            + '            </div>'
            + '            <select class="form-select" id="ruHabitacion" disabled required><option value="">Selecciona hotel y fechas…</option></select>'
            + '            <div class="alert flash flash-aviso d-none mt-2 mb-0" id="ruSinDisp"><i class="bi bi-exclamation-triangle-fill"></i><div></div></div>'
            + '          </div>'
            + '        </div>'
            + '        <div class="card-tn mt-3 d-none" id="ruResumen">'
            + '          <div class="card-body-tn py-3">'
            + '            <div class="d-flex justify-content-between align-items-start flex-wrap gap-2">'
            + '              <div>'
            + '                <div class="fw-bold" id="ruResHotel"></div>'
            + '                <div class="small text-muted" id="ruResHab"></div>'
            + '                <div class="small mt-1" id="ruResFechas"></div>'
            + '              </div>'
            + '              <div class="text-end">'
            + '                <div class="small text-muted" id="ruResTarifa"></div>'
            + '                <div class="fs-5 fw-bold money" id="ruResTotal"></div>'
            + '              </div>'
            + '            </div>'
            + '            <div class="small text-muted mt-2 pt-2 border-top"><i class="bi bi-hourglass-split me-1"></i>'
            + '              <span id="ruResNota">Al confirmar, la habitación quedará retenida para completar el pago.</span>'
            + '            </div>'
            + '          </div>'
            + '        </div>'
            + '      </div>'
            + '      <div class="modal-footer border-top">'
            + '        <button type="button" class="btn btn-soft" data-bs-dismiss="modal">Cancelar</button>'
            + '        <button type="submit" class="btn btn-emerald" id="ruEnviar" disabled>'
            + '          <i class="bi bi-check2-circle me-1"></i>Confirmar y continuar al pago'
            + '        </button>'
            + '      </div>'
            + '    </form>'
            + '  </div>'
            + '</div>';
        document.body.appendChild(wrap);
        enlazarEventos();
    }

    function el(id) { return document.getElementById(id); }

    function mostrarError(msg) {
        var box = el('ruError');
        if (!box) { return; }
        if (!msg) {
            box.classList.add('d-none');
            box.querySelector('div').textContent = '';
            return;
        }
        box.querySelector('div').textContent = msg;
        box.classList.remove('d-none');
    }

    function mostrarSinDisp(msg) {
        var box = el('ruSinDisp');
        if (!box) { return; }
        if (!msg) {
            box.classList.add('d-none');
            box.querySelector('div').textContent = '';
            return;
        }
        box.querySelector('div').textContent = msg;
        box.classList.remove('d-none');
    }

    function personasTotales() {
        var ad = parseInt(el('ruAdultos').value, 10);
        var ni = parseInt(el('ruNinos').value, 10);
        if (isNaN(ad) || ad < 0) { ad = 0; }
        if (isNaN(ni) || ni < 0) { ni = 0; }
        return { adultos: ad, ninos: ni, total: ad + ni };
    }

    function validarFechasLocal() {
        var ent = el('ruEntrada').value;
        var sal = el('ruSalida').value;
        if (!ent || !sal) {
            return { ok: false, msg: 'Selecciona fecha de entrada (check-in) y de salida (check-out).' };
        }
        if (ent < hoyIso) {
            return { ok: false, msg: 'La fecha de entrada no puede ser anterior a hoy (' + TN.fecha(hoyIso) + ').' };
        }
        var noches = diffDias(ent, sal);
        if (noches < 1) {
            return { ok: false, msg: 'La fecha de salida debe ser al menos 1 día posterior a la entrada.' };
        }
        if (noches > maxNoches) {
            return { ok: false, msg: 'La estancia máxima es de ' + maxNoches + ' noches.' };
        }
        return { ok: true, entrada: ent, salida: sal, noches: noches };
    }

    function actualizarEstadoEnvio() {
        var btn = el('ruEnviar');
        var f = validarFechasLocal();
        var p = personasTotales();
        var hotelId = el('ruHotel').value;
        var habId = el('ruHabitacion').value;
        var tel = (el('ruTelefono').value || '').replace(/\D/g, '');
        var telAyuda = el('ruTelAyuda');

        if (telAyuda) {
            if (!tel) {
                telAyuda.textContent = 'Obligatorio: 10 dígitos numéricos.';
                telAyuda.className = 'form-text small text-muted';
            } else if (tel.length < 10) {
                telAyuda.textContent = 'Faltan ' + (10 - tel.length) + ' dígito(s).';
                telAyuda.className = 'form-text small text-danger';
            } else {
                telAyuda.textContent = 'Teléfono válido.';
                telAyuda.className = 'form-text small text-success';
            }
        }

        var listo = !enviando && !cargandoDisp && !!hotelId && !!habId && f.ok && p.adultos >= 1 && p.ninos >= 0 && tel.length === 10;
        btn.disabled = !listo;
        actualizarResumen(f, p, habId);
    }

    function actualizarResumen(f, p, habId) {
        var box = el('ruResumen');
        if (!f.ok || !habId) {
            box.classList.add('d-none');
            return;
        }
        var hab = habsActuales.find(function (x) { return String(x.idHabitacion) === String(habId); });
        if (!hab) {
            box.classList.add('d-none');
            return;
        }
        var precio = Number(hab.precioBase || 0);
        var total = Number(hab.totalEstimado != null ? hab.totalEstimado : (precio * f.noches));
        el('ruResHotel').textContent = hab.hotelNombre + (hab.hotelCiudad ? ' · ' + hab.hotelCiudad : '');
        el('ruResHab').textContent = 'Hab. ' + hab.numero + ' · ' + hab.tipoNombre + ' · Piso ' + hab.piso
            + ' · Capacidad máx. ' + hab.capacidad + ' pers.';
        el('ruResFechas').textContent = TN.fecha(f.entrada) + ' → ' + TN.fecha(f.salida)
            + ' (' + f.noches + (f.noches === 1 ? ' noche' : ' noches') + ' · ' + p.total
            + (p.total === 1 ? ' huésped)' : ' huéspedes)');
        el('ruResTarifa').textContent = TN.money(precio) + ' / noche × ' + f.noches;
        el('ruResTotal').textContent = TN.money(total);
        el('ruResNota').textContent = 'El monto final se verifica en el servidor. Al confirmar tendrás '
            + minutosRetencion + ' minutos para completar el pago simulado.';
        box.classList.remove('d-none');
    }

    function programarDisponibilidad() {
        clearTimeout(debounceTimer);
        debounceTimer = setTimeout(consultarDisponibilidad, 160);
    }

    function consultarDisponibilidad() {
        var selHab = el('ruHabitacion');
        var estado = el('ruDispEstado');
        var hotelId = el('ruHotel').value;
        var tipoId = el('ruTipo').value;
        var f = validarFechasLocal();
        var p = personasTotales();

        mostrarError('');
        mostrarSinDisp('');

        if (!hotelId) {
            habsActuales = [];
            selHab.innerHTML = '<option value="">Selecciona primero un hotel…</option>';
            selHab.disabled = true;
            estado.textContent = '';
            actualizarEstadoEnvio();
            return;
        }
        if (!f.ok) {
            habsActuales = [];
            selHab.innerHTML = '<option value="">Corrige las fechas para ver disponibilidad…</option>';
            selHab.disabled = true;
            estado.textContent = '';
            mostrarError(f.msg);
            actualizarEstadoEnvio();
            return;
        }
        if (p.adultos < 1 || p.ninos < 0) {
            habsActuales = [];
            selHab.innerHTML = '<option value="">Indica al menos 1 adulto…</option>';
            selHab.disabled = true;
            estado.textContent = '';
            mostrarError('Debe haber al menos 1 huésped adulto y los niños no pueden ser negativos.');
            actualizarEstadoEnvio();
            return;
        }

        var seq = ++reqSeq;
        cargandoDisp = true;
        selHab.disabled = true;
        selHab.innerHTML = '<option value="">Consultando habitaciones disponibles…</option>';
        estado.textContent = 'Verificando…';
        actualizarEstadoEnvio();

        var qs = '?idHotel=' + encodeURIComponent(hotelId)
            + '&fechaEntrada=' + encodeURIComponent(f.entrada)
            + '&fechaSalida=' + encodeURIComponent(f.salida)
            + '&personas=' + encodeURIComponent(p.total);
        if (tipoId) { qs += '&idTipo=' + encodeURIComponent(tipoId); }

        TN.get('/api/usuario/disponibilidad' + qs).then(function (data) {
            if (seq !== reqSeq) { return; }
            cargandoDisp = false;
            habsActuales = data.habitaciones || [];
            var totalDisp = data.totalDisponibles || habsActuales.length;
            if (!habsActuales.length) {
                selHab.innerHTML = '<option value="">Sin habitaciones disponibles</option>';
                selHab.disabled = true;
                estado.textContent = '0 disponibles';
                mostrarSinDisp('No hay habitaciones disponibles en este hotel para esas fechas y ' + p.total
                    + (p.total === 1 ? ' huésped' : ' huéspedes')
                    + (tipoId ? ' en el tipo seleccionado' : '')
                    + '. Prueba cambiando las fechas, quitando el filtro de tipo o eligiendo otra sede.');
                actualizarEstadoEnvio();
                return;
            }
            var prev = selHab.getAttribute('data-prev') || '';
            selHab.innerHTML = habsActuales.map(function (h) {
                return '<option value="' + h.idHabitacion + '">Hab. ' + TN.esc(h.numero) + ' · ' + TN.esc(h.tipoNombre)
                    + ' · Piso ' + h.piso + ' · Máx. ' + h.capacidad + ' pers. · ' + TN.money(h.precioBase) + '/noche</option>';
            }).join('');
            if (prev && habsActuales.some(function (h) { return String(h.idHabitacion) === String(prev); })) {
                selHab.value = prev;
            }
            selHab.disabled = false;
            estado.textContent = totalDisp + (totalDisp === 1 ? ' disponible' : ' disponibles');
            actualizarEstadoEnvio();
        }).catch(function (err) {
            if (seq !== reqSeq) { return; }
            cargandoDisp = false;
            habsActuales = [];
            selHab.innerHTML = '<option value="">No se pudo consultar disponibilidad</option>';
            selHab.disabled = true;
            estado.textContent = '';
            mostrarError(err.message || 'No se pudo consultar la disponibilidad.');
            actualizarEstadoEnvio();
        });
    }

    function enlazarEventos() {
        el('ruEntrada').addEventListener('change', function () {
            var ent = el('ruEntrada').value;
            if (ent) {
                var minSal = sumarDias(ent, 1);
                el('ruSalida').min = minSal;
                if (!el('ruSalida').value || el('ruSalida').value <= ent) {
                    el('ruSalida').value = minSal;
                }
            }
            programarDisponibilidad();
        });

        el('ruSalida').addEventListener('change', programarDisponibilidad);
        el('ruHotel').addEventListener('change', function () {
            el('ruHabitacion').removeAttribute('data-prev');
            programarDisponibilidad();
        });
        el('ruTipo').addEventListener('change', function () {
            el('ruHabitacion').removeAttribute('data-prev');
            programarDisponibilidad();
        });
        el('ruAdultos').addEventListener('input', programarDisponibilidad);
        el('ruNinos').addEventListener('input', programarDisponibilidad);
        el('ruHabitacion').addEventListener('change', function () {
            el('ruHabitacion').setAttribute('data-prev', el('ruHabitacion').value);
            actualizarEstadoEnvio();
        });
        el('ruTelefono').addEventListener('input', function () {
            var limpio = el('ruTelefono').value.replace(/\D/g, '').slice(0, 10);
            if (el('ruTelefono').value !== limpio) { el('ruTelefono').value = limpio; }
            actualizarEstadoEnvio();
        });

        el('formReservaUsuario').addEventListener('submit', function (e) {
            e.preventDefault();
            if (enviando) { return; }
            var f = validarFechasLocal();
            var p = personasTotales();
            var hotelId = el('ruHotel').value;
            var habId = el('ruHabitacion').value;
            var tel = (el('ruTelefono').value || '').replace(/\D/g, '');

            if (!hotelId) { mostrarError('Selecciona un hotel.'); return; }
            if (!f.ok) { mostrarError(f.msg); return; }
            if (p.adultos < 1) { mostrarError('Debe haber al menos 1 huésped adulto.'); return; }
            if (!habId) { mostrarError('Selecciona una habitación disponible.'); return; }
            if (tel.length !== 10) { mostrarError('El teléfono debe tener exactamente 10 dígitos.'); return; }

            mostrarError('');
            enviando = true;
            var btn = el('ruEnviar');
            var textoOrig = btn.innerHTML;
            btn.disabled = true;
            btn.innerHTML = '<span class="spinner-border spinner-border-sm me-2"></span>Creando reservación…';

            TN.post('/api/usuario/mis-reservaciones', {
                idHotel: Number(hotelId),
                idHabitacion: Number(habId),
                fechaEntrada: f.entrada,
                fechaSalida: f.salida,
                adultos: p.adultos,
                ninos: p.ninos,
                telefono: tel,
                ciudadProcedencia: (el('ruCiudad').value || '').trim() || null
            }).then(function (resp) {
                enviando = false;
                btn.innerHTML = textoOrig;
                if (modalInst) { modalInst.hide(); }
                if (typeof onCreadaCb === 'function') {
                    try { onCreadaCb(resp); } catch (ignored) { }
                }
                TN.flash('exito', resp.mensaje || 'Reservación creada. Completa el pago para confirmarla.');
                if (resp.urlPago) {
                    location.href = resp.urlPago;
                } else {
                    TNLayout.showFlash('exito', resp.mensaje || 'Reservación creada.');
                }
            }).catch(function (err) {
                enviando = false;
                btn.innerHTML = textoOrig;
                mostrarError(err.message || 'No se pudo completar la reservación.');
                if (err.status === 409) {
                    consultarDisponibilidad();
                } else {
                    actualizarEstadoEnvio();
                }
            });
        });
    }

    function cargarCatalogo() {
        if (catalogo) { return Promise.resolve(catalogo); }
        return TN.get('/api/usuario/opciones-reserva').then(function (d) {
            catalogo = d;
            if (d.hoy) { hoyIso = d.hoy; }
            if (d.maxNoches) { maxNoches = Number(d.maxNoches); }
            if (d.minutosRetencion) { minutosRetencion = Number(d.minutosRetencion); }
            return d;
        });
    }

    function open(opts) {
        opts = opts || {};
        asegurarModal();
        if (typeof opts.onCreada === 'function') { onCreadaCb = opts.onCreada; }
        mostrarError('');
        mostrarSinDisp('');

        var uLocal = TN.getUser() || {};
        el('ruNombre').value = uLocal.nombre || '';
        el('ruCorreo').value = uLocal.correo || '';

        if (!modalInst) {
            modalInst = bootstrap.Modal.getOrCreateInstance(el('modalReservaUsuario'));
        }
        modalInst.show();

        cargarCatalogo().then(function (d) {
            var u = d.usuario || uLocal;
            el('ruNombre').value = u.nombre || '';
            el('ruCorreo').value = u.correo || '';

            var hoteles = d.hoteles || [];
            var selHotel = el('ruHotel');
            selHotel.innerHTML = (hoteles.length > 1 ? '<option value="">Selecciona una sede…</option>' : '')
                + hoteles.map(function (h) {
                    return '<option value="' + h.idHotel + '">' + TN.esc(h.nombre)
                        + (h.ciudad ? ' (' + TN.esc(h.ciudad) + ')' : '') + '</option>';
                }).join('');
            if (opts.idHotel) {
                selHotel.value = String(opts.idHotel);
            } else if (hoteles.length === 1) {
                selHotel.value = String(hoteles[0].idHotel);
            } else if (opts.idTipo && hoteles.length > 0) {
                // Si entró desde una tarjeta de tipo de habitación, preselecciona la primera sede para mostrar disponibilidad al instante
                selHotel.value = String(hoteles[0].idHotel);
            }

            var tipos = d.tipos || [];
            var selTipo = el('ruTipo');
            selTipo.innerHTML = '<option value="">Todos los tipos</option>'
                + tipos.map(function (t) {
                    return '<option value="' + t.idTipo + '">' + TN.esc(t.nombre)
                        + ' · hasta ' + t.capacidad + ' pers. · ' + TN.money(t.precioBase) + '/noche</option>';
                }).join('');
            if (opts.idTipo) {
                selTipo.value = String(opts.idTipo);
            }

            el('ruEntrada').min = hoyIso;
            if (!el('ruEntrada').value || el('ruEntrada').value < hoyIso) {
                el('ruEntrada').value = hoyIso;
            }
            var minSal = sumarDias(el('ruEntrada').value, 1);
            el('ruSalida').min = minSal;
            if (!el('ruSalida').value || el('ruSalida').value <= el('ruEntrada').value) {
                el('ruSalida').value = minSal;
            }

            consultarDisponibilidad();
        }).catch(function (err) {
            mostrarError(err.message || 'No se pudieron cargar las opciones de reservación.');
        });
    }

    function init(opts) {
        opts = opts || {};
        if (typeof opts.onCreada === 'function') { onCreadaCb = opts.onCreada; }
        asegurarModal();
        if (!document.body.dataset.ruDelegado) {
            document.body.dataset.ruDelegado = '1';
            document.addEventListener('click', function (e) {
                var btn = e.target.closest('[data-abrir-reserva-manual]');
                if (!btn) { return; }
                e.preventDefault();
                open({
                    idTipo: btn.getAttribute('data-tipo-id') || null,
                    idHotel: btn.getAttribute('data-hotel-id') || null
                });
            });
        }
    }

    window.TNReservaUsuario = { init: init, open: open };
})();
