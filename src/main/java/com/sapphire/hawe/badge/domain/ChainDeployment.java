package com.sapphire.hawe.badge.domain;
public record ChainDeployment(Long chainId, String contractAddress) {
	@Override public String toString() { return "ChainDeployment[chainId=" + chainId + "]"; }
}
