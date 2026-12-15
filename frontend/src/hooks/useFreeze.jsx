import { useState } from 'react';
import api from '../api/axiosClient';
import { errorMessage } from '../api/errors';
import { queryClient, useAccountControls } from '../api/queries';
import { approvalHeader, useApproval } from './useApproval';

/**
 * Freezing and unfreezing payments. Freezing is one tap; unfreezing asks for the passkey or
 * authenticator code, because a stolen session must not be able to undo it. Render `dialog`.
 */
export const useFreeze = () => {
  const controls = useAccountControls();
  const { withApproval, dialog } = useApproval();
  const [busy, setBusy] = useState(false);
  const [problem, setProblem] = useState('');

  const run = async (send) => {
    setBusy(true);
    setProblem('');
    try {
      await send();
      await queryClient.invalidateQueries({ queryKey: ['controls'] });
    } catch (error) {
      if (!error.cancelled) setProblem(errorMessage(error));
    } finally {
      setBusy(false);
    }
  };

  return {
    frozen: controls.data?.frozen,
    frozenAt: controls.data?.frozenAt,
    loading: controls.isPending,
    busy,
    problem,
    dialog,
    freeze: () => run(() => api.post('/api/account/freeze')),
    unfreeze: () => run(() => withApproval(
      { type: 'CHANGE_SECURITY', note: 'Unfreeze payments on this account' },
      (approvalId) => api.post('/api/account/unfreeze', null, approvalHeader(approvalId)),
    )),
  };
};
