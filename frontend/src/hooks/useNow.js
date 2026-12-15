import { useEffect, useState } from 'react';

/** The current time, moving on each minute, for countdowns and "is this still soon". */
export const useNow = () => {
  const [now, setNow] = useState(() => Date.now());
  useEffect(() => {
    const timer = setInterval(() => setNow(Date.now()), 60_000);
    return () => clearInterval(timer);
  }, []);
  return now;
};
