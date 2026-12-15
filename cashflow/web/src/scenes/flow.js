/*
 * "The Flow": paper invoices travel along a gentle ribbon; as each arrives it folds into an
 * emerald coin that settles on a growing stack. Warm daylight on ivory. Slow and calm: it should
 * feel like money arriving, not like a game.
 *
 * Plain three.js, no files: geometry is built here, the invoices and the coin face are drawn on
 * canvases at run time, and the light comes from three's built-in room environment. The amounts
 * are made up; nothing about any user is drawn. Loaded lazily, only when SceneHost allows 3D.
 */
import {
  BufferAttribute, BufferGeometry, CanvasTexture, CatmullRomCurve3, Color, CylinderGeometry, DirectionalLight,
  DoubleSide, Group, HemisphereLight, Mesh, MeshBasicMaterial, MeshPhysicalMaterial, MeshStandardMaterial,
  NeutralToneMapping, PerspectiveCamera, PlaneGeometry, PMREMGenerator, Scene, SRGBColorSpace, Vector3,
  WebGLRenderer,
} from 'three';
import { RoomEnvironment } from 'three/addons/environments/RoomEnvironment.js';

const MAX_DPR = 1.5;
const SLOW_FPS = 30;
const SLOW_FOR_MS = 2000;
const STACK_MAX = 14;
const COIN_H = 0.11;

// Made-up invoices: amounts and due dates are examples, not anyone's data
const SAMPLES = [
  ['₹18,400', 'Due 14 Jan'], ['₹7,250', 'Due 22 Jan'], ['₹42,000', 'Due 3 Feb'],
  ['₹11,800', 'Due 9 Feb'], ['₹26,500', 'Due 17 Feb'], ['₹9,960', 'Due 28 Feb'],
];

const canvas = (width, height) => {
  const element = document.createElement('canvas');
  element.width = width;
  element.height = height;
  return [element, element.getContext('2d')];
};

/** One invoice on warm paper: a title, ruled lines, the amount and the due date. */
const drawInvoice = ([amount, due], index) => {
  const [element, g] = canvas(360, 480);
  g.fillStyle = '#fbf8f1';
  g.fillRect(0, 0, 360, 480);
  // fibre
  g.globalAlpha = 0.05;
  for (let i = 0; i < 900; i += 1) {
    g.fillStyle = i % 2 ? '#87651f' : '#5a625b';
    g.fillRect(Math.random() * 360, Math.random() * 480, 1.2, 1.2);
  }
  g.globalAlpha = 1;
  g.fillStyle = '#0c5c45';
  g.fillRect(0, 0, 360, 10);
  g.fillStyle = '#1b201c';
  g.font = '600 34px Georgia, serif';
  g.fillText('INVOICE', 30, 70);
  g.fillStyle = '#87651f';
  g.font = '500 20px system-ui, "Segoe UI", sans-serif';
  g.fillText(`No. ${1040 + index}`, 30, 102);
  g.strokeStyle = '#e6dfd0';
  g.lineWidth = 3;
  for (let y = 150; y <= 300; y += 30) {
    g.beginPath();
    g.moveTo(30, y);
    g.lineTo(30 + (y % 60 ? 300 : 220), y);
    g.stroke();
  }
  g.strokeStyle = '#1b201c';
  g.lineWidth = 2;
  g.beginPath();
  g.moveTo(30, 350);
  g.lineTo(330, 350);
  g.stroke();
  g.fillStyle = '#1b201c';
  g.font = '700 44px system-ui, "Segoe UI", "Nirmala UI", sans-serif';
  g.fillText(amount, 30, 410);
  g.fillStyle = '#b42318';
  g.font = '600 22px system-ui, "Segoe UI", sans-serif';
  g.fillText(due, 30, 450);
  return element;
};

/** The coin's face: emerald with a brass ring and the rupee sign. */
const drawCoinFace = () => {
  const [element, g] = canvas(256, 256);
  const fill = g.createRadialGradient(110, 100, 10, 128, 128, 128);
  fill.addColorStop(0, '#2d9a74');
  fill.addColorStop(1, '#0a4d3a');
  g.fillStyle = fill;
  g.fillRect(0, 0, 256, 256);
  g.strokeStyle = '#d2b06a';
  g.lineWidth = 9;
  g.beginPath();
  g.arc(128, 128, 104, 0, Math.PI * 2);
  g.stroke();
  g.fillStyle = '#e8cf92';
  g.font = '700 120px system-ui, "Segoe UI", "Nirmala UI", sans-serif';
  g.textAlign = 'center';
  g.textBaseline = 'middle';
  g.fillText('₹', 128, 136);
  return element;
};

/** A soft round shadow under the stack. */
const drawShadow = () => {
  const [element, g] = canvas(128, 128);
  const fill = g.createRadialGradient(64, 64, 4, 64, 64, 64);
  fill.addColorStop(0, 'rgba(60,48,20,0.32)');
  fill.addColorStop(1, 'rgba(60,48,20,0)');
  g.fillStyle = fill;
  g.fillRect(0, 0, 128, 128);
  return element;
};

/** A flat strip along `curve`, facing the camera, `width` wide. */
const ribbonGeometry = (curve, width, segments = 220) => {
  const positions = new Float32Array((segments + 1) * 2 * 3);
  const uvs = new Float32Array((segments + 1) * 2 * 2);
  const indices = [];
  const toward = new Vector3(0, 0, 1);
  const side = new Vector3();
  for (let i = 0; i <= segments; i += 1) {
    const u = i / segments;
    const point = curve.getPointAt(u);
    const tangent = curve.getTangentAt(u);
    side.crossVectors(tangent, toward).normalize().multiplyScalar(width / 2);
    // a slow twist along its length
    side.applyAxisAngle(tangent, Math.sin(u * Math.PI * 2) * 0.22);
    positions.set([point.x + side.x, point.y + side.y, point.z + side.z, point.x - side.x, point.y - side.y, point.z - side.z], i * 6);
    uvs.set([u, 0, u, 1], i * 4);
    if (i < segments) {
      const a = i * 2;
      indices.push(a, a + 1, a + 2, a + 1, a + 3, a + 2);
    }
  }
  const geometry = new BufferGeometry();
  geometry.setAttribute('position', new BufferAttribute(positions, 3));
  geometry.setAttribute('uv', new BufferAttribute(uvs, 2));
  geometry.setIndex(indices);
  geometry.computeVertexNormals();
  return geometry;
};

/**
 * Starts the scene in `element`. Returns { dispose }.
 * `onReady` is called after the first frame; `onFallback` when the poster should take over.
 */
export const mount = (element, { onReady, onFallback, compact: forceCompact } = {}) => {
  const compact = forceCompact ?? element.clientWidth < 640;
  const renderer = new WebGLRenderer({ antialias: !compact, alpha: true, powerPreference: 'low-power' });
  renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, MAX_DPR));
  renderer.outputColorSpace = SRGBColorSpace;
  renderer.toneMapping = NeutralToneMapping;
  renderer.domElement.setAttribute('aria-hidden', 'true');
  renderer.domElement.style.width = '100%';
  renderer.domElement.style.height = '100%';
  element.appendChild(renderer.domElement);

  const scene = new Scene();
  const pmrem = new PMREMGenerator(renderer);
  const room = new RoomEnvironment();
  const environment = pmrem.fromScene(room, 0.04).texture;
  scene.environment = environment;
  scene.environmentIntensity = 0.5;

  const camera = new PerspectiveCamera(compact ? 36 : 30, 1, 0.1, 60);
  // On wide screens the words take the left half, so the flow is framed in the right half
  const look = new Vector3(compact ? 2.8 : 2.0, compact ? 0 : 0.3, 0);
  const home = new Vector3(compact ? 2.8 : 1.6, compact ? 0.6 : 1.0, compact ? 10 : 16);
  camera.position.copy(home);

  // The ribbon, from off to the left, down and up again, ending above the stack
  const stackAt = new Vector3(6.3, -2.6, 0.6);
  const curve = new CatmullRomCurve3([
    new Vector3(-9, 2.4, -3), new Vector3(-4, 2.0, -1.5), new Vector3(0.8, 2.4, 0),
    new Vector3(3.4, 0.7, 0.6), new Vector3(5.9, 1.7, 0.5), new Vector3(7.0, 0.4, 0.5), new Vector3(6.3, -1.25, 0.6),
  ]);
  const ribbonGeo = ribbonGeometry(curve, 0.95);
  const ribbonMaterial = new MeshStandardMaterial({
    color: new Color('#cfe3d8'), roughness: 0.6, metalness: 0.05, side: DoubleSide, transparent: true, opacity: 0.6,
  });
  const ribbon = new Mesh(ribbonGeo, ribbonMaterial);
  const edgeGeo = ribbonGeometry(curve, 1.0);
  const edgeMaterial = new MeshStandardMaterial({
    color: new Color('#b08a3e'), metalness: 0.7, roughness: 0.35, side: DoubleSide, transparent: true, opacity: 0.35,
  });
  const edge = new Mesh(edgeGeo, edgeMaterial);
  edge.position.z = -0.01;
  scene.add(edge, ribbon);

  // The invoices
  const sheetGeo = new PlaneGeometry(0.54, 0.72);
  const sheetTextures = SAMPLES.map((sample, i) => {
    const texture = new CanvasTexture(drawInvoice(sample, i));
    texture.colorSpace = SRGBColorSpace;
    texture.anisotropy = Math.min(4, renderer.capabilities.getMaxAnisotropy());
    return texture;
  });
  const sheetMaterials = sheetTextures.map((map) => new MeshStandardMaterial({ map, roughness: 0.85, side: DoubleSide, transparent: true }));
  const count = compact ? 8 : 24;
  const sheets = Array.from({ length: count }, (_, i) => {
    const mesh = new Mesh(sheetGeo, sheetMaterials[i % sheetMaterials.length]);
    scene.add(mesh);
    return { mesh, u: i / count, wobble: Math.random() * Math.PI * 2 };
  });

  // The coins and their stack
  const coinGeo = new CylinderGeometry(0.36, 0.36, COIN_H, 48);
  const faceTexture = new CanvasTexture(drawCoinFace());
  faceTexture.colorSpace = SRGBColorSpace;
  const rimMaterial = new MeshStandardMaterial({ color: new Color('#b08a3e'), metalness: 0.85, roughness: 0.32 });
  const faceMaterial = new MeshPhysicalMaterial({ map: faceTexture, metalness: 0.1, roughness: 0.42, clearcoat: 0.5, clearcoatRoughness: 0.3, envMapIntensity: 0.6 });
  const coinMaterials = [rimMaterial, faceMaterial, faceMaterial];
  const stack = new Group();
  stack.position.copy(stackAt);
  scene.add(stack);
  const coins = [];
  const falling = [];
  let stackFade = 0;

  const shadowTexture = new CanvasTexture(drawShadow());
  const shadowMaterial = new MeshBasicMaterial({ map: shadowTexture, transparent: true, depthWrite: false });
  const shadowGeo = new PlaneGeometry(2.0, 0.9);
  const shadow = new Mesh(shadowGeo, shadowMaterial);
  shadow.rotation.x = -Math.PI / 2;
  shadow.position.set(stackAt.x, stackAt.y - COIN_H / 2 - 0.01, stackAt.z);
  scene.add(shadow);

  // Daylight: a warm key from the top left, and a sky-and-paper fill
  const key = new DirectionalLight('#fff3dc', 1.5);
  key.position.set(-5, 6, 7);
  scene.add(key, new HemisphereLight('#fffaf0', '#d9cbb0', 0.7));

  // The camera eases a little toward the pointer
  const pointer = { x: 0, y: 0 };
  const onPointer = (event) => {
    pointer.x = (event.clientX / window.innerWidth) * 2 - 1;
    pointer.y = (event.clientY / window.innerHeight) * 2 - 1;
  };
  window.addEventListener('pointermove', onPointer, { passive: true });

  const resize = () => {
    const width = Math.max(1, element.clientWidth);
    const height = Math.max(1, element.clientHeight);
    renderer.setSize(width, height, false);
    camera.aspect = width / height;
    camera.updateProjectionMatrix();
  };
  const resizer = new ResizeObserver(resize);
  resizer.observe(element);
  resize();

  // Runs only while visible: tab shown and canvas on screen
  let onScreen = true;
  const watcher = new IntersectionObserver(([entry]) => {
    onScreen = entry.isIntersecting;
    if (onScreen) loop();
  });
  watcher.observe(element);
  const onVisibility = () => {
    if (!document.hidden) loop();
  };
  document.addEventListener('visibilitychange', onVisibility);

  let fallenBack = false;
  const fallBack = () => {
    if (fallenBack) return;
    fallenBack = true;
    onFallback?.();
  };
  const onLost = (event) => {
    event.preventDefault();
    fallBack();
  };
  renderer.domElement.addEventListener('webglcontextlost', onLost);

  const newCoin = () => {
    const coin = new Mesh(coinGeo, coinMaterials);
    coin.rotation.y = Math.random() * Math.PI;
    return coin;
  };

  // The stack starts with a few coins, so the first picture is not empty
  for (let level = 0; level < 4; level += 1) {
    const coin = newCoin();
    coin.position.set(Math.sin(level * 2.4) * 0.03, level * COIN_H, 0);
    stack.add(coin);
    coins.push(coin);
  }

  // On phones the picture is drawn at most 30 times a second
  const frameGap = compact ? 1000 / 30 - 2 : 0;
  const end = curve.getPointAt(1);
  const tangentEnd = curve.getTangentAt(1);
  let frame = 0;
  let lastFrame = performance.now();
  let lastDraw = 0;
  let slowSince = null;
  let readied = false;
  let elapsed = 0;

  function loop() {
    if (frame || fallenBack) return;
    frame = requestAnimationFrame(tick);
  }

  function tick(now) {
    frame = 0;
    if (document.hidden || !onScreen || fallenBack) return;
    const gap = now - lastFrame;
    lastFrame = now;

    // The browser itself cannot keep up for two seconds: the poster is kinder
    if (gap > 1000 / SLOW_FPS + 4) {
      slowSince ??= now;
      if (now - slowSince > SLOW_FOR_MS) {
        fallBack();
        return;
      }
    } else {
      slowSince = null;
    }
    if (now - lastDraw < frameGap) {
      loop();
      return;
    }
    const delta = Math.min(0.1, (now - (lastDraw || now)) / 1000);
    lastDraw = now;
    elapsed += delta;

    // Sheets move along the ribbon; near the end each folds small and becomes a coin
    const speed = 0.024;
    sheets.forEach((sheet) => {
      sheet.u += speed * delta;
      if (sheet.u >= 1) {
        sheet.u -= 1;
        const coin = newCoin();
        coin.position.copy(end).sub(stackAt);
        coin.scale.setScalar(0.4);
        stack.add(coin);
        falling.push({ coin, t: 0, from: coin.position.clone(), level: coins.length + falling.length });
      }
      const u = sheet.u;
      const point = curve.getPointAt(u);
      const tangent = curve.getTangentAt(u);
      const { mesh } = sheet;
      mesh.position.set(point.x, point.y + 0.4, point.z + 0.05);
      const fold = u > 0.86 ? (u - 0.86) / 0.14 : 0;
      const appear = Math.min(1, u / 0.06);
      mesh.rotation.set(
        -0.1 + Math.sin(elapsed * 0.8 + sheet.wobble) * 0.06 + fold * 1.2,
        Math.sin(elapsed * 0.5 + sheet.wobble) * 0.18,
        Math.max(-0.35, Math.min(0.35, Math.atan2(tangent.y, Math.abs(tangent.x) + 0.2) * 0.4)),
      );
      mesh.scale.set(appear * (1 - fold * 0.65), appear * (1 - fold * 0.8), 1);
      mesh.visible = appear > 0.01 && fold < 0.98;
    });

    // Coins drop from the ribbon's end onto the stack and settle
    for (let i = falling.length - 1; i >= 0; i -= 1) {
      const drop = falling[i];
      drop.t = Math.min(1, drop.t + delta / 0.7);
      const e = 1 - (1 - drop.t) ** 3;
      const targetY = drop.level * COIN_H;
      drop.coin.position.set(
        drop.from.x * (1 - e) + (Math.sin(drop.level * 2.4) * 0.03) * e,
        drop.from.y * (1 - e) + targetY * e,
        drop.from.z * (1 - e),
      );
      drop.coin.scale.setScalar(0.4 + 0.6 * e);
      drop.coin.rotation.x = (1 - e) * (tangentEnd.y > 0 ? -0.8 : 0.8);
      if (drop.t >= 1) {
        coins.push(drop.coin);
        falling.splice(i, 1);
      }
    }

    // A full stack sinks away gently, and a new one begins
    if (coins.length >= STACK_MAX && falling.length === 0) stackFade = Math.min(1, stackFade + delta / 1.2);
    if (stackFade > 0) {
      stack.position.y = stackAt.y - stackFade * 0.4;
      stack.scale.setScalar(1 - stackFade * 0.15);
      coins.forEach((coin) => { coin.visible = stackFade < 0.98; });
      if (stackFade >= 1) {
        coins.splice(0).forEach((coin) => stack.remove(coin));
        stackFade = 0;
        stack.position.copy(stackAt);
        stack.scale.setScalar(1);
      }
    }
    stack.rotation.y = Math.sin(elapsed * 0.3) * 0.15;

    camera.position.x += (home.x + pointer.x * 0.4 - camera.position.x) * 0.03;
    camera.position.y += (home.y - pointer.y * 0.25 - camera.position.y) * 0.03;
    camera.lookAt(look);

    renderer.render(scene, camera);
    if (!readied) {
      readied = true;
      onReady?.();
    }
    loop();
  }
  loop();

  return {
    dispose: () => {
      fallenBack = true;
      cancelAnimationFrame(frame);
      window.removeEventListener('pointermove', onPointer);
      document.removeEventListener('visibilitychange', onVisibility);
      renderer.domElement.removeEventListener('webglcontextlost', onLost);
      resizer.disconnect();
      watcher.disconnect();
      [ribbonGeo, edgeGeo, sheetGeo, coinGeo, shadowGeo, ribbonMaterial, edgeMaterial, rimMaterial, faceMaterial,
        shadowMaterial, faceTexture, shadowTexture, environment, ...sheetTextures, ...sheetMaterials]
        .forEach((item) => item.dispose());
      room.dispose?.();
      pmrem.dispose();
      renderer.dispose();
      renderer.domElement.remove();
    },
  };
};
