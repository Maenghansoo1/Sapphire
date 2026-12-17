package com.sapphire.hawe.badge.service;
import com.sapphire.hawe.badge.dao.*;
import com.sapphire.hawe.badge.domain.*;
import com.sapphire.hawe.global.config.*;
import java.time.*;
import java.math.BigInteger;
import java.util.*;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class ChainBurnTests {
	BadgeChainClient chain=mock(BadgeChainClient.class);
	BurnJobMapper jobs=mock(BurnJobMapper.class);
	BadgeMintProperties settings=new BadgeMintProperties(null,null,null,null,null,Duration.ZERO,null,null);
	BadgeBalanceMonitor monitor=new BadgeBalanceMonitor(chain,settings);
	ChainBurnWorker worker=new ChainBurnWorker(chain,jobs,settings,monitor);
	LocalDateTime now=LocalDateTime.now();
	String address="0x"+"1".repeat(40);
	BurnJob job=new BurnJob(1L,address,0,0,now);
	@BeforeEach void setup() { when(jobs.findDue(any(),anyInt())).thenReturn(List.of(job)); }
	@Test void burnsAllThenRequiresDelayedEmptyChecksAndHandlesLateMint() {
		doReturn(List.of(BigInteger.ONE,BigInteger.TWO,BigInteger.TEN)).when(chain).tokensOf(address);
		when(chain.sendBurn(any())).thenReturn(new SentTx("hash",BigInteger.ZERO));
		when(chain.receipt(any())).thenReturn(Optional.empty());
		worker.processDue(now); verify(chain,times(3)).sendBurn(any());
		verify(jobs).markProgress(1L,now.plusMinutes(1),0,0,null);
		doReturn(List.of()).when(chain).tokensOf(address); worker.processDue(now);
		verify(jobs).markProgress(1L,now.plusMinutes(10),1,0,null);
		when(jobs.findDue(any(),anyInt())).thenReturn(List.of(new BurnJob(1L,address,0,1,now)));
		new ChainBurnWorker(chain,jobs,settings,monitor).processDue(now); verify(jobs).markDone(1L);
	}
	@Test void lateTokenResetsEmptyChecksBeforeTwoMoreEmptyChecks() {
		var fake=new FakeBadgeChainClient();
		var burning=new ChainBurnWorker(fake,jobs,settings,new BadgeBalanceMonitor(fake,settings));
		burning.processDue(now);
		when(jobs.findDue(any(),anyInt())).thenReturn(List.of(new BurnJob(1L,address,0,1,now)));
		fake.sendMint(address,"FIRST_SUBMISSION"); burning.processDue(now);
		assertTrue(fake.tokensOf(address).isEmpty());
		verify(jobs).markProgress(1L,now.plusMinutes(1),0,0,null);
		verify(jobs,never()).markDone(any());
	}
	@Test void rateLimitsDoNotConsumeAttemptsAndLowBalanceSkipsBurns() {
		when(chain.tokensOf(address)).thenThrow(new TransientChainException("RATE_LIMITED"));
		assertThrows(TransientChainException.class,()->worker.processDue(now)); verify(jobs,never()).markProgress(any(),any(),anyInt(),anyInt(),any());
		doReturn(List.of(BigInteger.ONE)).when(chain).tokensOf(address); monitor.markLow(); worker.processDue(now); verify(chain,never()).sendBurn(any());
	}
	@Test void transientBackoffExhaustionAndPermanentFailure() {
		when(chain.tokensOf(address)).thenThrow(new TransientChainException("RPC_UNAVAILABLE"));
		worker.processDue(now); verify(jobs).markProgress(1L,now.plusSeconds(30),0,1,"RPC_UNAVAILABLE");
		when(jobs.findDue(any(),anyInt())).thenReturn(List.of(new BurnJob(1L,address,7,0,now)));
		worker.processDue(now); verify(jobs).markDead(1L,"RPC_UNAVAILABLE");
		doReturn(List.of(BigInteger.ONE,BigInteger.TWO)).when(chain).tokensOf(address);
		when(chain.sendBurn(any())).thenThrow(new PermanentChainException("NONEXISTENT_TOKEN")); worker.processDue(now); verify(chain,times(2)).sendBurn(any());
		doThrow(new PermanentChainException("NOT_MINTER")).when(chain).sendBurn(any()); worker.processDue(now); verify(jobs).markDead(1L,"NOT_MINTER");
	}
}
