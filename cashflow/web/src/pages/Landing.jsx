import { useCallback } from 'react';
import { BellRing, CalendarClock, FolderArchive, ShieldCheck } from 'lucide-react';
import { t } from '../i18n';
import { LanguageButton, Reveal, Tilt } from '../ui';
import SceneHost from '../scenes/SceneHost';
import FlowPoster from '../scenes/FlowPoster';
import Login from './Login';

const loadFlow = () => import('../scenes/flow');

const FEATURES = [
  [CalendarClock, 'f1Title', 'f1Text'],
  [BellRing, 'f2Title', 'f2Text'],
  [FolderArchive, 'f3Title', 'f3Text'],
];
const STEPS = [['s1Title', 's1Text'], ['s2Title', 's2Text'], ['s3Title', 's3Text']];

/** Lights the steps one by one as they pass the middle of the screen. */
function useStepLighting() {
  return useCallback((list) => {
    if (!list) return undefined;
    const items = [...list.children];
    const light = (upTo) => {
      items.forEach((item, i) => item.classList.toggle('lit', i <= upTo));
      list.style.setProperty('--lit', String(Math.max(0, upTo) / Math.max(1, items.length - 1)));
    };
    if (typeof IntersectionObserver === 'undefined') {
      light(items.length - 1);
      return undefined;
    }
    const watcher = new IntersectionObserver((entries) => {
      entries.forEach((entry) => {
        if (entry.isIntersecting) light(items.indexOf(entry.target));
      });
    }, { rootMargin: '-45% 0px -45% 0px' });
    items.forEach((item) => watcher.observe(item));
    return () => watcher.disconnect();
  }, []);
}

/** The public front page: what Dueflow does, and the sign-in card. */
export default function Landing({ onSignedIn, onLanguage }) {
  const lightSteps = useStepLighting();
  return (
    <>
      <main className="landing" id="content">
        <section className="hero">
          <SceneHost load={loadFlow} poster={<FlowPoster />} className="scene-host hero-scene" />
          <div className="hero-copy">
            <span className="eyebrow">Dueflow · {t('trial')}</span>
            <h1>{t('heroTitle')}</h1>
            <p className="lead">{t('heroLead')}</p>
            <p className="assure"><ShieldCheck aria-hidden="true" className="ok-icon" /><span>{t('noMoney')}</span></p>
            <p className="muted demo-note">{t('trialNote')}</p>
          </div>
          <div className="glass signin-card" id="sign-in">
            <Login onSignedIn={onSignedIn} />
          </div>
        </section>

        <section className="section" aria-labelledby="features-title">
          <h2 id="features-title">{t('featuresTitle')}</h2>
          <p className="section-lead">{t('featuresLead')}</p>
          <div className="features">
            {FEATURES.map(([Icon, title, text], i) => (
              <Reveal key={title} delay={i * 3}>
                <Tilt className="card feature">
                  <span className="icon-badge" aria-hidden="true"><Icon /></span>
                  <h3>{t(title)}</h3>
                  <p>{t(text)}</p>
                </Tilt>
              </Reveal>
            ))}
          </div>
        </section>

        <section className="section" aria-labelledby="how-title">
          <h2 id="how-title">{t('howTitle')}</h2>
          <ol className="how" ref={lightSteps}>
            {STEPS.map(([title, text], i) => (
              <li key={title}>
                <span className="dot" aria-hidden="true">{i + 1}</span>
                <div>
                  <h3>{t(title)}</h3>
                  <p>{t(text)}</p>
                </div>
              </li>
            ))}
          </ol>
        </section>
      </main>
      <footer className="site-footer">
        <div className="inner">
          <span>© Dueflow · {t('trial')}</span>
          <span>{t('legalSoon')}</span>
          <LanguageButton onLanguage={onLanguage} />
        </div>
      </footer>
    </>
  );
}
