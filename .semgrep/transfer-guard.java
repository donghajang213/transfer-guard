class Fixture {

    void sql(JdbcTemplate jdbcTemplate, String owner) {
        // ruleid: tg-sql-string-concat
        jdbcTemplate.queryForList("SELECT * FROM accounts WHERE owner_username = '" + owner + "'");

        // ruleid: tg-sql-string-concat
        String sql = "SELECT * FROM accounts WHERE owner_username = '" + owner + "'";
        jdbcTemplate.queryForList(sql);

        // ok: tg-sql-string-concat
        jdbcTemplate.queryForList("SELECT * FROM accounts WHERE owner_username = ?", owner);
    }

    void log(Logger log, Account account, String accountNumber) {
        // ruleid: tg-account-number-plain-log
        log.info("account {}", account.getAccountNumber());

        // ruleid: tg-account-number-plain-log
        log.warn("account=" + accountNumber);

        // ok: tg-account-number-plain-log
        log.info("account {}", AccountNumberMasker.mask(account.getAccountNumber()));
    }
}
