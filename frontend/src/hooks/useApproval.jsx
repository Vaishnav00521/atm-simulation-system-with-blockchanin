import React, { useState } from 'react';
import ApprovalDialog from '../components/payments/ApprovalDialog';

/** Request settings that carry an approval, if there is one. */
export const approvalHeader = (approvalId) =>
  (approvalId ? { headers: { 'X-Approval': approvalId } } : undefined);

/**
 * withApproval(terms, send) sends the request and, if the server asks for an approval, asks
 * the user and sends it again with one. Render `dialog` somewhere outside any form. When the
 * user cancels, it throws an error whose `cancelled` is true.
 */
export const useApproval = () => {
  const [request, setRequest] = useState(null);

  const ask = (terms) => new Promise((resolve, reject) => setRequest({ terms, resolve, reject }));

  const withApproval = async (terms, send) => {
    try {
      return await send();
    } catch (error) {
      if (error.response?.data?.code !== 'APPROVAL_REQUIRED') throw error;
      return send(await ask(terms));
    }
  };

  const dialog = request && (
    <ApprovalDialog
      terms={request.terms}
      onApproved={(approvalId) => {
        setRequest(null);
        request.resolve(approvalId);
      }}
      onCancel={() => {
        setRequest(null);
        request.reject(Object.assign(new Error('Approval cancelled'), { cancelled: true }));
      }}
    />
  );

  return { withApproval, dialog };
};
