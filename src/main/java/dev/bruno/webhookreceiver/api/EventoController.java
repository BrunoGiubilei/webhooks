package dev.bruno.webhookreceiver.api;

import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** API de leitura da tabela webhook usada pelo console (Streamlit). */
@RestController
@RequestMapping("/api/eventos")
public class EventoController {

    private final EventoRepositorio repositorio;

    public EventoController(EventoRepositorio repositorio) {
        this.repositorio = repositorio;
    }

    @GetMapping
    public RespostaEventos listar(
            @RequestParam(required = false) List<Integer> status,
            @RequestParam(required = false) String empresa,
            @RequestParam(required = false) String erp,
            @RequestParam(required = false) String evento,
            @RequestParam(required = false) String texto,
            @RequestParam(defaultValue = "100") int limite,
            @RequestParam(defaultValue = "0") int offset) {

        if (limite < 1 || limite > 500) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "limite deve estar entre 1 e 500");
        }
        if (offset < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "offset nao pode ser negativo");
        }
        if (status != null && status.stream().anyMatch(s -> s == null || s < 1 || s > 5)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "status deve estar entre 1 e 5");
        }
        return repositorio.listar(new FiltroEventos(
                status, vazioParaNulo(empresa), vazioParaNulo(erp),
                vazioParaNulo(evento), vazioParaNulo(texto), limite, offset));
    }

    @GetMapping("/resumo")
    public ResumoStatus resumo() {
        return repositorio.resumo();
    }

    @GetMapping("/opcoes")
    public OpcoesEventos opcoes() {
        return repositorio.opcoes();
    }

    @GetMapping("/{id}")
    public EventoDetalhe detalhar(@PathVariable long id) {
        return repositorio.detalhar(id).orElseThrow(() -> new ResponseStatusException(
                HttpStatus.NOT_FOUND, "evento " + id + " nao encontrado"));
    }

    private static String vazioParaNulo(String valor) {
        return valor == null || valor.isBlank() ? null : valor.trim();
    }
}
