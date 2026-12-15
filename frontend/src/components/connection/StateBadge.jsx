import Badge from '../ui/Badge';
import { stateOf } from './labels';

/** The link's state as a pill: a colour, a dot and the words, so that colour is never the only sign. */
const StateBadge = ({ state }) => {
  const { label, tone } = stateOf(state);
  return <Badge tone={tone}>{label}</Badge>;
};

export default StateBadge;
