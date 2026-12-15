/*
 * "The Vault": an obsidian bank card with a gold chip and a brushed-gold edge, floating over a
 * dark mirror floor, with a warm rim light passing across it and gold dust drifting in the light.
 *
 * Plain three.js, no files: the geometry is built here, the card face is drawn on a canvas at
 * run time and the lighting comes from three's built-in room environment. Nothing about the user
 * is drawn. Loaded lazily, and only when SceneHost decides 3D is allowed.
 */
import {
  ACESFilmicToneMapping, AdditiveBlending, BufferAttribute, BufferGeometry, CanvasTexture, Color,
  DirectionalLight, Group, Mesh, MeshPhysicalMaterial, MeshStandardMaterial, PerspectiveCamera,
  PlaneGeometry, PMREMGenerator, Points, PointsMaterial, Scene, SpotLight, SRGBColorSpace,
  WebGLRenderer,
} from 'three';
import { RoundedBoxGeometry } from 'three/addons/geometries/RoundedBoxGeometry.js';
import { RoomEnvironment } from 'three/addons/environments/RoomEnvironment.js';
import { Reflector } from 'three/addons/objects/Reflector.js';

const CARD_W = 3.4;
const CARD_H = 2.14;
const MAX_DPR = 1.5;
const SLOW_FPS = 30;
const SLOW_FOR_MS = 2000;

/** The card face, drawn on a canvas: obsidian, a gold chip, the contactless mark and the name. */
const drawFace = (back = false) => {
  const canvas = document.createElement('canvas');
  canvas.width = 1024;
  canvas.height = 644;
  const g = canvas.getContext('2d');
  const radius = 54;
  g.beginPath();
  g.roundRect(0, 0, canvas.width, canvas.height, radius);
  g.clip();

  const base = g.createLinearGradient(0, 0, canvas.width, canvas.height);
  base.addColorStop(0, '#1d1d25');
  base.addColorStop(0.55, '#0b0b0f');
  base.addColorStop(1, '#17171e');
  g.fillStyle = base;
  g.fillRect(0, 0, canvas.width, canvas.height);

  // Fine brushed lines
  g.globalAlpha = 0.05;
  g.strokeStyle = '#f2e1b0';
  for (let y = 0; y < canvas.height; y += 3) {
    g.beginPath();
    g.moveTo(0, y + Math.random());
    g.lineTo(canvas.width, y + Math.random());
    g.stroke();
  }
  g.globalAlpha = 1;

  const gold = g.createLinearGradient(0, 0, canvas.width, 0);
  gold.addColorStop(0, '#b48d3e');
  gold.addColorStop(0.45, '#f2e1b0');
  gold.addColorStop(0.7, '#d8b76e');
  gold.addColorStop(1, '#b48d3e');

  if (back) {
    g.fillStyle = '#050507';
    g.fillRect(0, 90, canvas.width, 120);
    g.fillStyle = gold;
    g.font = '600 34px Georgia, serif';
    g.fillText('DEMONSTRATION CARD · NO REAL MONEY', 72, 560);
    return canvas;
  }

  // The chip
  const chip = g.createLinearGradient(110, 240, 250, 340);
  chip.addColorStop(0, '#f2e1b0');
  chip.addColorStop(0.5, '#d8b76e');
  chip.addColorStop(1, '#8a6a2c');
  g.fillStyle = chip;
  g.beginPath();
  g.roundRect(110, 236, 150, 112, 18);
  g.fill();
  g.strokeStyle = 'rgba(20,17,10,0.35)';
  g.lineWidth = 3;
  [[110, 292, 260, 292], [160, 236, 160, 348], [210, 236, 210, 348], [110, 264, 160, 264], [210, 320, 260, 320]]
    .forEach(([x1, y1, x2, y2]) => {
      g.beginPath();
      g.moveTo(x1, y1);
      g.lineTo(x2, y2);
      g.stroke();
    });

  // Contactless mark
  g.strokeStyle = 'rgba(216,183,110,0.75)';
  g.lineWidth = 7;
  g.lineCap = 'round';
  [26, 46, 66].forEach((r) => {
    g.beginPath();
    g.arc(860, 120, r, -Math.PI / 3.2, Math.PI / 3.2);
    g.stroke();
  });

  // The name, embossed: a dark offset under gold
  g.font = '600 64px Georgia, "Times New Roman", serif';
  g.fillStyle = 'rgba(0,0,0,0.6)';
  g.fillText('GLOBAL ATM', 113, 543);
  g.fillStyle = gold;
  g.fillText('GLOBAL ATM', 110, 540);
  g.font = '500 34px Georgia, serif';
  g.fillStyle = 'rgba(243,238,227,0.55)';
  g.fillText('••••  ••••  ••••  0000', 110, 446);
  g.font = '600 26px Georgia, serif';
  g.fillStyle = 'rgba(216,183,110,0.8)';
  g.fillText('DEMO', 820, 560);

  // Edge highlight
  g.strokeStyle = 'rgba(216,183,110,0.55)';
  g.lineWidth = 4;
  g.beginPath();
  g.roundRect(2, 2, canvas.width - 4, canvas.height - 4, radius);
  g.stroke();
  return canvas;
};

/**
 * Starts the scene in `element`. Returns { dispose, fly, dim }.
 * `onReady` is called after the first frame; `onFallback` when the poster should take over.
 */
export const mount = (element, { onReady, onFallback, compact: forceCompact } = {}) => {
  const compact = forceCompact ?? element.clientWidth < 640;
  const renderer = new WebGLRenderer({ antialias: !compact, alpha: true, powerPreference: 'high-performance' });
  renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, MAX_DPR));
  renderer.outputColorSpace = SRGBColorSpace;
  renderer.toneMapping = ACESFilmicToneMapping;
  renderer.toneMappingExposure = 1.05;
  renderer.domElement.setAttribute('aria-hidden', 'true');
  renderer.domElement.style.width = '100%';
  renderer.domElement.style.height = '100%';
  renderer.domElement.style.display = 'block';
  element.appendChild(renderer.domElement);

  const scene = new Scene();
  const pmrem = new PMREMGenerator(renderer);
  const room = new RoomEnvironment();
  const environment = pmrem.fromScene(room, 0.04).texture;
  scene.environment = environment;
  scene.environmentIntensity = 0.55;

  const camera = new PerspectiveCamera(compact ? 38 : 32, 1, 0.1, 50);
  const home = { x: 0, y: compact ? 0.2 : 0.55, z: compact ? 6.4 : 7.2 };
  camera.position.set(home.x, home.y, home.z);

  // The card: a gold body, with obsidian faces set just inside its edge
  const card = new Group();
  const bodyGeometry = new RoundedBoxGeometry(CARD_W, CARD_H, 0.05, 6, 0.16);
  const bodyMaterial = new MeshPhysicalMaterial({ color: new Color('#b48d3e'), metalness: 1, roughness: 0.32, clearcoat: 0.6 });
  card.add(new Mesh(bodyGeometry, bodyMaterial));

  const faceGeometry = new PlaneGeometry(CARD_W - 0.03, CARD_H - 0.03);
  const textures = [new CanvasTexture(drawFace()), new CanvasTexture(drawFace(true))];
  textures.forEach((texture) => {
    texture.colorSpace = SRGBColorSpace;
    texture.anisotropy = Math.min(8, renderer.capabilities.getMaxAnisotropy());
  });
  const faceMaterials = textures.map((map) => new MeshPhysicalMaterial({
    map, transparent: true, metalness: 0.55, roughness: 0.3, clearcoat: 1, clearcoatRoughness: 0.12,
  }));
  const front = new Mesh(faceGeometry, faceMaterials[0]);
  front.position.z = 0.027;
  const back = new Mesh(faceGeometry, faceMaterials[1]);
  back.position.z = -0.027;
  back.rotation.y = Math.PI;
  card.add(front, back);
  card.rotation.set(0.12, -0.42, 0.04);
  scene.add(card);

  // The dark mirror floor (not on phones)
  let mirror = null;
  let floorShade = null;
  if (!compact) {
    mirror = new Reflector(new PlaneGeometry(24, 24), {
      textureWidth: Math.round(element.clientWidth * 0.5),
      textureHeight: Math.round(element.clientHeight * 0.5),
      color: new Color('#2a2a30'),
    });
    mirror.rotation.x = -Math.PI / 2;
    mirror.position.y = -1.75;
    floorShade = new Mesh(
      new PlaneGeometry(24, 24),
      new MeshStandardMaterial({ color: '#060608', transparent: true, opacity: 0.82, roughness: 1 }),
    );
    floorShade.rotation.x = -Math.PI / 2;
    floorShade.position.y = -1.74;
    scene.add(mirror, floorShade);
  }

  // Light: a warm key from the top left and a rim light that passes slowly across
  const key = new DirectionalLight('#fff4dc', 1.6);
  key.position.set(-4, 5, 6);
  const rim = new SpotLight('#f2c46e', 40, 20, Math.PI / 7, 0.7, 1.4);
  rim.position.set(4, 2, -2);
  rim.target = card;
  scene.add(key, rim);

  // Gold dust
  const count = compact ? 140 : 520;
  const positions = new Float32Array(count * 3);
  const speeds = new Float32Array(count);
  for (let i = 0; i < count; i += 1) {
    positions[i * 3] = (Math.random() - 0.5) * 12;
    positions[i * 3 + 1] = (Math.random() - 0.5) * 7;
    positions[i * 3 + 2] = (Math.random() - 0.5) * 6 - 1;
    speeds[i] = 0.05 + Math.random() * 0.12;
  }
  const dustGeometry = new BufferGeometry();
  dustGeometry.setAttribute('position', new BufferAttribute(positions, 3));
  const dustMaterial = new PointsMaterial({
    color: '#f2e1b0', size: compact ? 0.03 : 0.025, transparent: true, opacity: 0.7,
    blending: AdditiveBlending, depthWrite: false,
  });
  scene.add(new Points(dustGeometry, dustMaterial));

  // The camera eases a few degrees toward the pointer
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

  // Moments: the fly-through after signing in, and a brief dimming after a refusal
  let flight = null;
  let dimUntil = 0;

  let frame = 0;
  let last = performance.now();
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
    const delta = Math.min(0.1, (now - last) / 1000);
    last = now;
    elapsed += delta;

    // Too slow for two seconds: the poster is kinder
    if (delta > 1 / SLOW_FPS) {
      slowSince ??= now;
      if (now - slowSince > SLOW_FOR_MS && !flight) {
        fallBack();
        return;
      }
    } else {
      slowSince = null;
    }

    if (flight) {
      const t = Math.min(1, (now - flight.start) / flight.duration);
      const eased = t < 0.5 ? 4 * t * t * t : 1 - (-2 * t + 2) ** 3 / 2;
      card.rotation.set(flight.from.x * (1 - eased), flight.from.y * (1 - eased), flight.from.z * (1 - eased));
      card.position.y = 0;
      camera.position.set(home.x * (1 - eased), home.y * (1 - eased), home.z - (home.z + 1.5) * eased);
      camera.lookAt(0, 0, -2);
      renderer.domElement.style.opacity = String(1 - Math.max(0, (t - 0.55) / 0.45));
      if (t >= 1) {
        flight.done();
        flight = null;
      }
    } else {
      card.rotation.y = -0.42 + Math.sin(elapsed * 0.35) * 0.18;
      card.rotation.x = 0.12 + Math.sin(elapsed * 0.27) * 0.05;
      card.position.y = Math.sin(elapsed * 0.6) * 0.06;
      camera.position.x += (home.x + pointer.x * 0.35 - camera.position.x) * 0.04;
      camera.position.y += (home.y - pointer.y * 0.2 - camera.position.y) * 0.04;
      camera.lookAt(0, 0, 0);
    }

    rim.position.x = Math.sin(elapsed * 0.22) * 5;
    rim.position.z = -2 + Math.cos(elapsed * 0.22) * 2;
    const dim = now < dimUntil ? 0.45 : 1;
    key.intensity += (1.6 * dim - key.intensity) * 0.12;
    rim.intensity += (40 * dim - rim.intensity) * 0.12;

    for (let i = 0; i < count; i += 1) {
      positions[i * 3 + 1] += speeds[i] * delta;
      if (positions[i * 3 + 1] > 3.6) positions[i * 3 + 1] = -3.6;
    }
    dustGeometry.attributes.position.needsUpdate = true;

    renderer.render(scene, camera);
    if (!readied) {
      readied = true;
      onReady?.();
    }
    loop();
  }
  loop();

  return {
    /** The card turns face-on and the camera moves through it; resolves after 700 ms. */
    fly: () => new Promise((resolve) => {
      if (fallenBack || document.hidden) {
        resolve();
        return;
      }
      flight = { start: performance.now(), duration: 700, from: card.rotation.clone(), done: resolve };
      loop();
    }),
    /** Dims the light for a moment: nothing alarming, just less glow. */
    dim: () => {
      dimUntil = performance.now() + 700;
    },
    dispose: () => {
      fallenBack = true;
      cancelAnimationFrame(frame);
      window.removeEventListener('pointermove', onPointer);
      document.removeEventListener('visibilitychange', onVisibility);
      renderer.domElement.removeEventListener('webglcontextlost', onLost);
      resizer.disconnect();
      watcher.disconnect();
      [bodyGeometry, faceGeometry, dustGeometry, bodyMaterial, dustMaterial, environment, ...textures, ...faceMaterials]
        .forEach((item) => item.dispose());
      room.dispose?.();
      pmrem.dispose();
      if (mirror) {
        mirror.geometry.dispose();
        mirror.dispose?.();
        floorShade.geometry.dispose();
        floorShade.material.dispose();
      }
      renderer.dispose();
      renderer.domElement.remove();
    },
  };
};
