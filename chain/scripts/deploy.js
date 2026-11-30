import { network, globalOptions } from "hardhat";
import { join } from "node:path";
import { chainRoot, deployBadge, networkSettings } from "./lib/badge-deploy.js";

try {
  const name = globalOptions.network;
  const settings = networkSettings(name);
  const { ethers } = await network.create(name);
  const [deployer] = await ethers.getSigners();
  await deployBadge({ ethers, networkName: name, expectedChainId: settings.chainId, deployer,
    minterAddress: process.env.CHAIN_MINTER_ADDRESS, baseURI: process.env.CHAIN_BASE_URI,
    tokenName: process.env.CHAIN_TOKEN_NAME ?? "HAWE Badge", tokenSymbol: process.env.CHAIN_TOKEN_SYMBOL ?? "HAWEB",
    existingAddress: process.env.CHAIN_EXISTING_ADDRESS, outDir: join(chainRoot, "deployments") });
} catch (error) {
  console.error(error.constructor.name === "InputError" ? error.message : "Deployment connection failed; check network configuration, keystore and signer funds.");
  process.exitCode = 1;
}
