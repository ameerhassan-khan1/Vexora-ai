create index if not exists device_access_requests_reviewed_by_idx
  on public.device_access_requests(reviewed_by);
