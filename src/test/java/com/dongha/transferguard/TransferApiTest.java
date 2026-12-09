package com.dongha.transferguard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.dongha.transferguard.common.BusinessException;
import com.dongha.transferguard.transfer.TransferRequest;
import com.dongha.transferguard.transfer.TransferService;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class TransferApiTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransferService transferService;

    @BeforeEach
    void resetData() {
        jdbc.update("DELETE FROM audit_logs");
        jdbc.update("DELETE FROM transfers");
        jdbc.update("UPDATE accounts SET balance = 1000000 WHERE id = 1");
        jdbc.update("UPDATE accounts SET balance = 500000 WHERE id = 2");
    }

    private ResultActions transfer(String user, String key, long from, long to, long amount) throws Exception {
        return mvc.perform(post("/api/transfers")
            .with(httpBasic(user, user + "-local-pw"))
            .header("Idempotency-Key", key)
            .contentType(MediaType.APPLICATION_JSON)
            .content("""
                {"fromAccountId":%d,"toAccountId":%d,"amount":%d}
                """.formatted(from, to, amount)));
    }

    private long balance(long accountId) {
        return jdbc.queryForObject("SELECT balance FROM accounts WHERE id = ?", Long.class, accountId);
    }

    private int transferCount() {
        return jdbc.queryForObject("SELECT count(*) FROM transfers", Integer.class);
    }

    @Test
    @DisplayName("정상 송금이면 두 계좌의 잔액이 바뀐다")
    void transferSucceeds() throws Exception {
        transfer("alice", "k1", 1, 2, 100_000).andExpect(status().isOk());

        assertThat(balance(1)).isEqualTo(900_000);
        assertThat(balance(2)).isEqualTo(600_000);
    }

    @Test
    @DisplayName("같은 Idempotency-Key로 다시 보내면 송금은 한 번만 되고 응답도 같다")
    void sameKeyTransfersOnce() throws Exception {
        String first = transfer("alice", "k1", 1, 2, 100_000)
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String second = transfer("alice", "k1", 1, 2, 100_000)
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertThat(second).isEqualTo(first);
        assertThat(transferCount()).isEqualTo(1);
        assertThat(balance(1)).isEqualTo(900_000);
    }

    @Test
    @DisplayName("같은 키로 다른 금액을 보내면 409")
    void sameKeyDifferentAmountIsRejected() throws Exception {
        transfer("alice", "k1", 1, 2, 100_000).andExpect(status().isOk());

        transfer("alice", "k1", 1, 2, 200_000)
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.title").value("IDEMPOTENCY_KEY_REUSED"));
        assertThat(balance(1)).isEqualTo(900_000);
    }

    @Test
    @DisplayName("잔액이 부족하면 422이고 잔액은 그대로다")
    void insufficientBalanceIsRejected() throws Exception {
        jdbc.update("UPDATE accounts SET balance = 1000 WHERE id = 2");

        transfer("bob", "k1", 2, 1, 2000)
            .andExpect(status().is(422))
            .andExpect(jsonPath("$.title").value("INSUFFICIENT_BALANCE"));
        assertThat(balance(2)).isEqualTo(1000);
    }

    @Test
    @DisplayName("1회 한도를 넘으면 422")
    void perTransferLimitIsEnforced() throws Exception {
        transfer("alice", "k1", 1, 2, 500_001)
            .andExpect(status().is(422))
            .andExpect(jsonPath("$.title").value("PER_TRANSFER_LIMIT_EXCEEDED"));
    }

    @Test
    @DisplayName("1일 한도를 넘으면 422")
    void dailyLimitIsEnforced() throws Exception {
        transfer("alice", "k1", 1, 2, 500_000).andExpect(status().isOk());
        transfer("alice", "k2", 1, 2, 500_000).andExpect(status().isOk());

        transfer("alice", "k3", 1, 2, 1)
            .andExpect(status().is(422))
            .andExpect(jsonPath("$.title").value("DAILY_LIMIT_EXCEEDED"));
    }

    @Test
    @DisplayName("남의 계좌에서는 출금할 수 없다")
    void cannotWithdrawFromOthersAccount() throws Exception {
        transfer("alice", "k1", 2, 1, 1000).andExpect(status().isNotFound());

        assertThat(balance(2)).isEqualTo(500_000);
    }

    @Test
    @DisplayName("남의 계좌와 없는 계좌는 똑같이 404")
    void othersAccountLooksLikeMissingAccount() throws Exception {
        mvc.perform(get("/api/accounts/2").with(httpBasic("alice", "alice-local-pw")))
            .andExpect(status().isNotFound());
        mvc.perform(get("/api/accounts/999").with(httpBasic("alice", "alice-local-pw")))
            .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("로그인하지 않으면 401")
    void anonymousIsRejected() throws Exception {
        mvc.perform(get("/api/accounts/1")).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("동시에 20건을 보내도 잔액은 음수가 되지 않는다")
    void concurrentTransfersKeepBalanceSafe() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(5);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger succeeded = new AtomicInteger();
        AtomicInteger rejected = new AtomicInteger();
        List<Future<?>> results = new ArrayList<>();

        for (int i = 0; i < 20; i++) {
            String key = "c" + i;
            results.add(pool.submit(() -> {
                start.await();
                try {
                    transferService.transfer("alice", key, new TransferRequest(1L, 2L, 200_000L));
                    succeeded.incrementAndGet();
                } catch (BusinessException e) {
                    rejected.incrementAndGet();
                }
                return null;
            }));
        }
        start.countDown();
        for (Future<?> result : results) {
            result.get(30, TimeUnit.SECONDS);
        }
        pool.shutdown();

        assertThat(succeeded.get()).isEqualTo(5);
        assertThat(rejected.get()).isEqualTo(15);
        assertThat(balance(1)).isZero();
        assertThat(transferCount()).isEqualTo(5);
    }
}