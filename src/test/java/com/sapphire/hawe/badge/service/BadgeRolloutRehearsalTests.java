package com.sapphire.hawe.badge.service;

import com.sapphire.hawe.badge.dao.*;
import com.sapphire.hawe.badge.domain.*;
import com.sapphire.hawe.global.config.ChainProperties;
import com.sapphire.hawe.global.time.SeoulTime;
import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.*;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.annotation.DirtiesContext;
import org.web3j.crypto.Credentials;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.doReturn;

@Tag("chain-it")
@EnabledIfEnvironmentVariable(named = "HAWE_CHAIN_IT_RPC_URL", matches = ".+")
@SpringBootTest(properties = {"hawe.chain.enabled=true", "hawe.chain.chain-id=31337", "hawe.chain.confirmations=1",
		"hawe.chain.contract-address=${HAWE_CHAIN_IT_CONTRACT}", "hawe.chain.explorer-base-url=https://sepolia.basescan.org",
		"hawe.chain.worker.burn-start-delay=0s","hawe.chain.worker.burn-recheck-delay=1s","hawe.chain.worker.burn-resend-delay=1s",
		"spring.datasource.hikari.maximum-pool-size=4","spring.datasource.hikari.minimum-idle=1",
		"hawe.chain.worker.initial-delay=1h", "hawe.chain.worker.poll-interval=1h",
		"hawe.chain.worker.confirm-wait=5s", "hawe.chain.worker.receipt-poll-interval=100ms"})
@org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
@Import(BadgeRolloutRehearsalTests.Config.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class BadgeRolloutRehearsalTests {

	static ChainProperties properties(String url) { return new ChainProperties(true,null,url,31337L,System.getenv("HAWE_CHAIN_IT_CONTRACT"),"https://sepolia.basescan.org",1,500000L,BigDecimal.TEN,java.time.Duration.ofMillis(200),java.time.Duration.ofMillis(300)); }
	static class SwitchableClient extends JsonRpcBadgeChainClient {
		boolean broken, hideReceipt;
		int sends;
		final JsonRpcBadgeChainClient bad;
		SwitchableClient() {
			super(properties(System.getenv("HAWE_CHAIN_IT_RPC_URL")),()->Optional.of(Credentials.create(System.getenv("HAWE_CHAIN_IT_MINTER_KEY"))),new ObjectMapper());
			bad=new JsonRpcBadgeChainClient(properties("http://127.0.0.1:1"),()->Optional.of(Credentials.create(System.getenv("HAWE_CHAIN_IT_MINTER_KEY"))),new ObjectMapper());
		}
		@Override public java.math.BigInteger minterBalanceWei() { return broken ? bad.minterBalanceWei() : super.minterBalanceWei(); }
		@Override public Optional<java.math.BigInteger> tokenIdOf(String a,String c) { return broken ? bad.tokenIdOf(a,c) : super.tokenIdOf(a,c); }
		@Override public com.sapphire.hawe.badge.domain.SentTx sendMint(String a,String c) { sends++; return super.sendMint(a,c); }
		@Override public Optional<com.sapphire.hawe.badge.domain.TxReceipt> receipt(String h) { return hideReceipt ? Optional.empty() : super.receipt(h); }
	}
	@TestConfiguration static class Config { @Bean @Primary SwitchableClient realLocalChain() { return new SwitchableClient(); } }
	@Autowired com.sapphire.hawe.withdraw.service.WithdrawService withdrawal;
	@Autowired ChainBurnWorker burnWorker;
	@Autowired BadgeAwardService award;
	@Autowired BadgeMintWorker worker;
	@MockitoSpyBean BadgeMapper badges;
	@Autowired BadgeChainClient chain;
	@Autowired ChainAccountMapper accounts;
	@Autowired JdbcTemplate jdbc;
	@MockitoBean BadgeChainEnableSweeper sweeper;

	@Autowired SwitchableClient client;
	@Autowired org.springframework.test.web.servlet.MockMvc mvc;
	@Autowired com.sapphire.hawe.global.security.JwtTokenProvider jwt;
	@Autowired com.sapphire.hawe.group.service.GroupService groups;
	@Autowired com.sapphire.hawe.group.service.MembershipService memberships;
	@Autowired MintJobMapper jobs;
	@Autowired BadgeMintRecorder recorder;
	@Autowired UserChainAccountService accountService;
	@Autowired com.sapphire.hawe.global.config.BadgeMintProperties settings;
	@Autowired ChainProperties chainSettings;
	final ObjectMapper json=new ObjectMapper();
	String auth(Long user) { return "Bearer "+jwt.createAccessToken(user,"rehearsal"); }
	Long user() {
		String email="d2-rollout-"+UUID.randomUUID()+"@test.com";
		jdbc.update("INSERT INTO users(nickname,email,password_hash,terms_agreed_at,privacy_agreed_at) VALUES('rollout',?,'unused',NOW(),NOW())",email);
		return jdbc.queryForObject("SELECT id FROM users WHERE email=?",Long.class,email);
	}
	BadgeMintWorker fresh() {
		var result=new BadgeMintWorker(client,accountService,jobs,recorder,sweeper,settings,chainSettings,new BadgeBalanceMonitor(client,settings),badges);
		org.springframework.test.util.ReflectionTestUtils.setField(result,"burnWorker",burnWorker); return result;
	}
	tools.jackson.databind.JsonNode rpc(String method,List<?> params) throws Exception {
		var request=java.net.http.HttpRequest.newBuilder(java.net.URI.create(System.getenv("HAWE_CHAIN_IT_RPC_URL"))).header("Content-Type","application/json").POST(java.net.http.HttpRequest.BodyPublishers.ofString(json.writeValueAsString(Map.of("jsonrpc","2.0","id",1,"method",method,"params",params)))).build();
		return json.readTree(java.net.http.HttpClient.newBuilder().version(java.net.http.HttpClient.Version.HTTP_1_1).build().send(request,java.net.http.HttpResponse.BodyHandlers.ofString()).body());
	}
	@Test void apiOutageRecoveryBalanceRestartSoulboundAndWithdrawal() throws Exception {
		doReturn(null).when(badges).latestConfirmedDeployment();
		Long owner=user(),other=user(),group=null; String address=null;
		var now=SeoulTime.now().plusSeconds(1);
		try {
			var request=new com.sapphire.hawe.group.dto.GroupCreateRequest("Rollout",null,null,1,List.of(new com.sapphire.hawe.group.dto.MissionSlotRequest(1,"00:00",null)));
			String body=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/groups").header("Authorization",auth(owner)).contentType("application/json").content(json.writeValueAsString(request))).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isCreated()).andReturn().getResponse().getContentAsString();
			group=json.readTree(body).get("id").asLong();
			String invite=jdbc.queryForObject("SELECT invite_code FROM `groups` WHERE id=?",String.class,group);
			mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/groups/join").header("Authorization",auth(other)).contentType("application/json").content(json.writeValueAsString(Map.of("code",invite)))).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
			Long mission=jdbc.queryForObject("SELECT id FROM missions WHERE group_id=?",Long.class,group);
			jdbc.update("UPDATE missions SET template='TEXT_FILL_BLANK',params='{}' WHERE id=?",mission);
			client.broken=true;
			mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart("/api/missions/"+mission+"/submissions").param("text","rehearsal").header("Authorization",auth(owner))).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isCreated());
			mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/missions/"+mission+"/submissions").header("Authorization",auth(owner))).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
			long deadline=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(10);
			while(badges.findByUserIdAndCode(owner,"FIRST_SUBMISSION")==null && System.nanoTime()<deadline) Thread.sleep(25);
			assertEquals(BadgeStatus.EARNED,badges.findByUserIdAndCode(owner,"FIRST_SUBMISSION").status());
			fresh().processOnce(now); assertEquals(0,client.sends);
			client.broken=false;
			rpc("hardhat_setBalance",List.of(client.minterAddress(),"0x1"));
			fresh().processOnce(now.plusSeconds(31)); assertEquals(0,client.sends);
			rpc("hardhat_setBalance",List.of(client.minterAddress(),"0x21e19e0c9bab2400000"));
			client.hideReceipt=true;
			fresh().processOnce(now.plusSeconds(32));
			assertEquals(BadgeStatus.MINTING,badges.findByUserIdAndCode(owner,"FIRST_SUBMISSION").status());
			client.hideReceipt=false; fresh().processOnce(now.plusSeconds(33)); assertEquals(1,client.sends);
			var badge=badges.findByUserIdAndCode(owner,"FIRST_SUBMISSION"); assertEquals(BadgeStatus.CONFIRMED,badge.status());
			address=jdbc.queryForObject("SELECT address FROM user_chain_accounts WHERE user_id=?",String.class,owner);
			String response=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/me/badges").header("Authorization",auth(owner))).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk()).andReturn().getResponse().getContentAsString();
			assertTrue(response.contains("ON_CHAIN")); assertTrue(response.contains("https://sepolia.basescan.org/token/"+chainSettings.contractAddress()+"?a="+badge.tokenId())); assertFalse(response.contains(address));
			java.nio.file.Files.writeString(java.nio.file.Path.of("target/d2-my-badges.json"),response);
			rpc("hardhat_impersonateAccount",List.of(address)); rpc("hardhat_setBalance",List.of(address,"0xde0b6b3a7640000"));
			String data="0x23b872dd"+"0".repeat(24)+address.substring(2)+"0".repeat(24)+"2".repeat(40)+String.format("%064x",new java.math.BigInteger(badge.tokenId()));
			var reverted=rpc("eth_call",List.of(Map.of("from",address,"to",chainSettings.contractAddress(),"data",data),"latest"));
			assertTrue(reverted.has("error")); assertTrue(reverted.toString().toLowerCase().contains(org.web3j.crypto.Hash.sha3String("Soulbound()").substring(2,10)));
			rpc("hardhat_stopImpersonatingAccount",List.of(address));
			mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete("/api/groups/"+group+"/members/me").header("Authorization",auth(other))).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isNoContent());
			mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete("/api/me").header("Authorization",auth(owner))).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isNoContent());
			for(int i=0;i<4;i++) worker.processOnce(now.plusMinutes(1).plusSeconds(i*2));
			assertTrue(client.tokensOf(address).isEmpty());
			assertEquals("DONE",jdbc.queryForObject("SELECT status FROM chain_burn_jobs WHERE address=?",String.class,address));
		} finally {
			client.broken=false; client.hideReceipt=false;
			if(group!=null && jdbc.queryForObject("SELECT COUNT(*) FROM `groups` WHERE id=?",Integer.class,group)>0) { memberships.leaveGroup(other,group,null); memberships.leaveGroup(owner,group,null); }
			for(Long user:List.of(owner,other)) {
				jdbc.update("DELETE j FROM badge_mint_jobs j JOIN user_badges b ON b.id=j.user_badge_id WHERE b.user_id=?",user);
				accounts.deleteByUserId(user); jdbc.update("DELETE FROM notifications WHERE from_user_id=? OR to_user_id=?",user,user);
				jdbc.update("DELETE FROM user_badges WHERE user_id=?",user); jdbc.update("DELETE FROM users WHERE id=?",user);
			}
			if(address!=null) jdbc.update("DELETE FROM chain_burn_jobs WHERE address=?",address);
			assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE email LIKE 'd2-rollout-%@test.com'",Integer.class));
		}
	}
}
