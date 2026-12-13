// Compiles contracts/src/GlobalATM.sol, deploys it and records the address in an env file.
//
//   node deploy.mjs [--env ../.env] [--rpc URL] [--fund ETH] [--force]
//
// The key is read from ETH_PRIVATE_KEY (environment, else the env file). On a local
// development chain (31337) a missing key is generated and the accounts are funded for free.
// Mainnet is refused.

import { existsSync, readFileSync, writeFileSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { ContractFactory, JsonRpcProvider, Wallet, formatEther, parseEther, toQuantity } from 'ethers';
import solc from 'solc';

const DEV_CHAIN = 31337n;
const MAINNET = 1n;
const here = dirname(fileURLToPath(import.meta.url));

function options(args) {
  const result = { env: resolve(here, '../.env'), rpc: null, fund: null, force: false };
  for (let i = 0; i < args.length; i++) {
    if (args[i] === '--force') result.force = true;
    else if (['--env', '--rpc', '--fund'].includes(args[i]) && args[i + 1] !== undefined) {
      result[args[i].slice(2)] = args[++i];
    } else throw new Error(`Unknown or incomplete option: ${args[i]}`);
  }
  result.env = resolve(result.env);
  return result;
}

function readEnv(path) {
  const values = {};
  if (!existsSync(path)) return values;
  for (const line of readFileSync(path, 'utf8').split(/\r?\n/)) {
    const match = line.match(/^\s*([A-Za-z_][A-Za-z0-9_]*)\s*=\s*(.*?)\s*$/);
    if (match) values[match[1]] = match[2];
  }
  return values;
}

// Changes only the named entries and keeps everything else as it was.
function writeEnv(path, updates) {
  const text = existsSync(path) ? readFileSync(path, 'utf8') : '';
  const newline = text.includes('\r\n') ? '\r\n' : '\n';
  const lines = text === '' ? [] : text.replace(/\r?\n$/, '').split(/\r?\n/);
  for (const [name, value] of Object.entries(updates)) {
    const index = lines.findIndex((line) => new RegExp(`^\\s*${name}\\s*=`).test(line));
    if (index >= 0) lines[index] = `${name}=${value}`;
    else lines.push(`${name}=${value}`);
  }
  writeFileSync(path, lines.join(newline) + newline);
}

function compile() {
  const source = readFileSync(resolve(here, '../contracts/src/GlobalATM.sol'), 'utf8');
  const output = JSON.parse(solc.compile(JSON.stringify({
    language: 'Solidity',
    sources: { 'GlobalATM.sol': { content: source } },
    settings: {
      evmVersion: 'paris',
      optimizer: { enabled: true, runs: 200 },
      outputSelection: { '*': { '*': ['abi', 'evm.bytecode.object'] } },
    },
  })));
  const errors = (output.errors ?? []).filter((error) => error.severity === 'error');
  if (errors.length) throw new Error(errors.map((error) => error.formattedMessage).join('\n'));
  const contract = output.contracts['GlobalATM.sol'].GlobalATM;
  return { abi: contract.abi, bytecode: contract.evm.bytecode.object };
}

async function main() {
  const opts = options(process.argv.slice(2));
  const file = readEnv(opts.env);
  const setting = (name) => process.env[name] || file[name] || '';

  const rpc = opts.rpc || setting('WEB3_RPC_URL') || 'http://127.0.0.1:8545';
  const provider = new JsonRpcProvider(rpc, undefined, { cacheTimeout: -1 });
  try {
    const { chainId } = await provider.getNetwork();
    if (chainId === MAINNET) throw new Error('This project is a demonstration: it does not deploy to mainnet.');
    const dev = chainId === DEV_CHAIN;
    const updates = {};

    let key = setting('ETH_PRIVATE_KEY');
    if (!key) {
      if (!dev) throw new Error('Set ETH_PRIVATE_KEY to the key of a funded test account.');
      key = Wallet.createRandom().privateKey;
      updates.ETH_PRIVATE_KEY = key;
      console.log('Generated a development key.');
    }
    const wallet = new Wallet(key.startsWith('0x') ? key : `0x${key}`, provider);
    if (dev && (await provider.getBalance(wallet.address)) < parseEther('10')) {
      await provider.send('anvil_setBalance', [wallet.address, toQuantity(parseEther('1000'))]);
    }

    let address = setting('ETH_CONTRACT_ADDRESS');
    if (!opts.force && address && (await provider.getCode(address)) !== '0x') {
      console.log(`Already deployed at ${address} on chain ${chainId}; use --force to deploy again.`);
    } else {
      if ((await provider.getBalance(wallet.address)) === 0n) {
        throw new Error(`${wallet.address} has no ether on chain ${chainId} to pay for the deployment.`);
      }
      const { abi, bytecode } = compile();
      const contract = await new ContractFactory(abi, bytecode, wallet).deploy();
      await contract.waitForDeployment();
      address = await contract.getAddress();
      console.log(`Deployed GlobalATM at ${address} on chain ${chainId}.`);
    }
    updates.ETH_CONTRACT_ADDRESS = address;

    const target = parseEther(opts.fund ?? (dev ? '100' : '0'));
    const held = await provider.getBalance(address);
    if (held < target) {
      await (await wallet.sendTransaction({ to: address, value: target - held })).wait();
    }
    console.log(`Treasury holds ${formatEther(await provider.getBalance(address))} ETH.`);

    writeEnv(opts.env, updates);
    console.log(`Recorded in ${opts.env}: ${Object.keys(updates).join(', ')}.`);
  } finally {
    provider.destroy();
  }
}

main().catch((error) => {
  // Messages only: error objects can carry the request, and with it the signed transaction
  console.error(error.shortMessage ?? error.message);
  process.exitCode = 1;
});
