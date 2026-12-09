package com.dongha.transferguard;

import org.springframework.boot.SpringApplication;

public class TestTransferGuardApplication {

	public static void main(String[] args) {
		SpringApplication.from(TransferGuardApplication::main).with(TestcontainersConfiguration.class).run(args);
	}

}
