import { configVariable, defineConfig } from "hardhat/config";
import hardhatToolboxMochaEthers from "@nomicfoundation/hardhat-toolbox-mocha-ethers";

export default defineConfig({
  plugins: [hardhatToolboxMochaEthers],
  solidity: "0.8.28",
  typechain: { outDir: "typechain-types" },
  networks: {
    localhost: { type: "http", url: "http://127.0.0.1:8545", chainId: 31337 },
    baseSepolia: {
      type: "http",
      chainType: "op",
      url: configVariable("CHAIN_BASE_SEPOLIA_RPC_URL"),
      accounts: [configVariable("CHAIN_DEPLOYER_PRIVATE_KEY")],
      chainId: 84532,
    },
  },
  verify: { etherscan: { apiKey: configVariable("CHAIN_ETHERSCAN_API_KEY") } },
});
