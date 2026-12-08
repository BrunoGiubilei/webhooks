package dev.bruno.webhookreceiver.api.estoque;

import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Consulta do estoque pelo console: saldos e histórico de movimentações. */
@RestController
@RequestMapping("/api/estoque")
public class EstoqueController {

    private final EstoqueConsultaRepositorio repositorio;

    public EstoqueController(EstoqueConsultaRepositorio repositorio) {
        this.repositorio = repositorio;
    }

    @GetMapping
    public List<SaldoEstoque> saldos(
            @RequestParam(required = false) Long empresaId,
            @RequestParam(required = false) Long depositoId) {
        return repositorio.saldos(empresaId, depositoId);
    }

    @GetMapping("/movimentacoes")
    public List<MovimentacaoResumo> movimentacoes(
            @RequestParam(required = false) Long empresaId,
            @RequestParam(required = false) Long produtoId,
            @RequestParam(defaultValue = "100") int limite) {
        if (limite < 1 || limite > 500) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "limite deve estar entre 1 e 500");
        }
        return repositorio.movimentacoes(empresaId, produtoId, limite);
    }
}
