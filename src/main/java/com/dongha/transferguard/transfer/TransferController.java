package com.dongha.transferguard.transfer;

import com.dongha.transferguard.common.BusinessException;
import jakarta.validation.Valid;
import java.security.Principal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/transfers")
public class TransferController {

    private final TransferService transferService;

    public TransferController(TransferService transferService) {
        this.transferService = transferService;
    }

    @PostMapping
    public TransferResponse transfer(@RequestHeader("Idempotency-Key") String idempotencyKey,
                                     @Valid @RequestBody TransferRequest request,
                                     Principal principal) {
        if (idempotencyKey.isBlank() || idempotencyKey.length() > 64) {
            throw new BusinessException(400, "INVALID_IDEMPOTENCY_KEY", "Idempotency-Key는 1~64자여야 합니다");
        }
        Transfer transfer = transferService.transfer(principal.getName(), idempotencyKey, request);
        return TransferResponse.from(transfer);
    }
}