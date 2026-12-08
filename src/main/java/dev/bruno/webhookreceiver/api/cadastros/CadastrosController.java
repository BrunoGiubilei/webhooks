package dev.bruno.webhookreceiver.api.cadastros;

import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Cadastros do modelo ERP usados pelo console: empresas, ERPs, eventos e
 * depositos. Leitura autenticada, escrita ADMIN (regra no SegurancaConfig).
 * Os PUT substituem o registro inteiro.
 */
@RestController
@RequestMapping("/api/cadastros")
public class CadastrosController {

    private final CadastrosRepositorio repositorio;

    public CadastrosController(CadastrosRepositorio repositorio) {
        this.repositorio = repositorio;
    }

    // ------------------------------------------------------------------ empresas

    @GetMapping("/empresas")
    public List<EmpresaResumo> listarEmpresas() {
        return repositorio.listarEmpresas();
    }

    @PostMapping("/empresas")
    public ResponseEntity<EmpresaResumo> criarEmpresa(@Valid @RequestBody PedidoEmpresa pedido) {
        return ResponseEntity.status(HttpStatus.CREATED).body(repositorio.criarEmpresa(pedido));
    }

    @PutMapping("/empresas/{id}")
    public EmpresaResumo atualizarEmpresa(
            @PathVariable long id, @Valid @RequestBody PedidoEmpresa pedido) {
        return repositorio.atualizarEmpresa(id, pedido);
    }

    // ----------------------------------------------------------------------- erps

    @GetMapping("/erps")
    public List<ErpResumo> listarErps() {
        return repositorio.listarErps();
    }

    @PostMapping("/erps")
    public ResponseEntity<ErpResumo> criarErp(@Valid @RequestBody PedidoErp pedido) {
        return ResponseEntity.status(HttpStatus.CREATED).body(repositorio.criarErp(pedido));
    }

    @PutMapping("/erps/{id}")
    public ErpResumo atualizarErp(@PathVariable long id, @Valid @RequestBody PedidoErp pedido) {
        return repositorio.atualizarErp(id, pedido);
    }

    // --------------------------------------------------------------------- eventos

    @GetMapping("/eventos")
    public List<EventoCatalogoResumo> listarEventos() {
        return repositorio.listarEventos();
    }

    @PostMapping("/eventos")
    public ResponseEntity<EventoCatalogoResumo> criarEvento(
            @Valid @RequestBody PedidoEventoCatalogo pedido) {
        return ResponseEntity.status(HttpStatus.CREATED).body(repositorio.criarEvento(pedido));
    }

    @PutMapping("/eventos/{id}")
    public EventoCatalogoResumo atualizarEvento(
            @PathVariable long id, @Valid @RequestBody PedidoEventoCatalogo pedido) {
        return repositorio.atualizarEvento(id, pedido);
    }

    // ------------------------------------------------------------------- depositos

    @GetMapping("/depositos")
    public List<DepositoResumo> listarDepositos() {
        return repositorio.listarDepositos();
    }

    @PostMapping("/depositos")
    public ResponseEntity<DepositoResumo> criarDeposito(@Valid @RequestBody PedidoDeposito pedido) {
        return ResponseEntity.status(HttpStatus.CREATED).body(repositorio.criarDeposito(pedido));
    }

    @PutMapping("/depositos/{id}")
    public DepositoResumo atualizarDeposito(
            @PathVariable long id, @Valid @RequestBody AtualizacaoDeposito atualizacao) {
        return repositorio.atualizarDeposito(id, atualizacao);
    }
}
