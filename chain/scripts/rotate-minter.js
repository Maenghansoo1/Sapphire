import { network, globalOptions } from "hardhat";
import { join } from "node:path";
import { chainRoot, rotateMinter, networkSettings } from "./lib/badge-deploy.js";

try {
  const name = globalOptions.network;
  const settings = networkSettings(name);
  const { ethers } = await network.create(name);
  const [admin] = await ethers.getSigners();
  await rotateMinter({ ethers, networkName: name, expectedChainId: settings.chainId, admin,
    contractAddress: process.env.CHAIN_EXISTING_ADDRESS, oldMinterAddress: process.env.CHAIN_OLD_MINTER_ADDRESS,
    newMinterAddress: process.env.CHAIN_NEW_MINTER_ADDRESS, outDir: join(chainRoot, "deployments") });
} catch (error) {
  console.error(error.constructor.name === "InputError" ? error.message : "Rotation connection failed; check network configuration, keystore and signer funds.");
  process.exitCode = 1;
}
