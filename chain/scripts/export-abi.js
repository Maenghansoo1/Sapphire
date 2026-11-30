import { exportAbi } from "./lib/badge-deploy.js";
try {
  console.log(`Exported abi/HaweBadge.json (${await exportAbi()})`);
} catch {
  console.error("ABI export failed; compile first and check output permissions.");
  process.exitCode = 1;
}
