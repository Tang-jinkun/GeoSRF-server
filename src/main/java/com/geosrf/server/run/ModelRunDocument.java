package com.geosrf.server.run;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Persists the lifecycle of a single model execution run.
 */
@Document(collection = "model_runs")
public class ModelRunDocument {

    @Id
    private String id;

    @Indexed
    private String modelId;

    private String modelName;

    @Indexed
    private RunStatus status = RunStatus.PENDING;

    /** Email of the user who submitted this run */
    private String ownerEmail;

    /** param name → file-path (for file inputs) or literal value */
    private Map<String, String> inputs = new LinkedHashMap<>();

    /** Accumulated stdout / stderr lines captured during execution */
    private List<String> logs = new ArrayList<>();

    /** Absolute path of the workspace directory used for this run (may be user-supplied). */
    private String workspacePath;

    /** Virtual folder path in the asset store where output files were uploaded. */
    private String outputAssetFolder;

    /** Files written to the workspace after execution */
    private List<OutputFileInfo> outputFiles = new ArrayList<>();

    private String errorMessage;

    private LocalDateTime createdAt = LocalDateTime.now();
    private LocalDateTime updatedAt = LocalDateTime.now();

    // ── Enums ────────────────────────────────────────────────────────────────

    public enum RunStatus { PENDING, RUNNING, COMPLETED, FAILED }

    // ── Nested DTO ───────────────────────────────────────────────────────────

    public static class OutputFileInfo {
        private String name;
        private String relativePath;   // relative to run workspace root
        private long   size;
        private String contentType;
        private String assetKey;       // storage key after upload to asset store

        public OutputFileInfo() {}

        public OutputFileInfo(String name, String relativePath, long size, String contentType) {
            this.name = name;
            this.relativePath = relativePath;
            this.size = size;
            this.contentType = contentType;
        }

        public String getName()         { return name;         }
        public void   setName(String n) { this.name = n;       }

        public String getRelativePath()         { return relativePath;         }
        public void   setRelativePath(String p) { this.relativePath = p;       }

        public long   getSize()         { return size;         }
        public void   setSize(long s)   { this.size = s;       }

        public String getContentType()         { return contentType;         }
        public void   setContentType(String c) { this.contentType = c;       }

        public String getAssetKey()             { return assetKey;            }
        public void   setAssetKey(String k)     { this.assetKey = k;          }
    }

    // ── Getters / Setters ────────────────────────────────────────────────────

    public String      getId()              { return id;          }
    public void        setId(String id)     { this.id = id;       }

    public String      getModelId()             { return modelId;      }
    public void        setModelId(String v)     { this.modelId = v;   }

    public String      getModelName()           { return modelName;    }
    public void        setModelName(String v)   { this.modelName = v; }

    public String      getOwnerEmail()              { return ownerEmail;    }
    public void        setOwnerEmail(String v)       { this.ownerEmail = v; }

    public RunStatus   getStatus()              { return status;       }
    public void        setStatus(RunStatus v)   { this.status = v;    }

    public String getWorkspacePath()             { return workspacePath;    }
    public void   setWorkspacePath(String v)     { this.workspacePath = v; }

    public String getOutputAssetFolder()                 { return outputAssetFolder;    }
    public void   setOutputAssetFolder(String v)         { this.outputAssetFolder = v; }

    public Map<String, String> getInputs()               { return inputs;      }
    public void                setInputs(Map<String, String> v) { this.inputs = v; }

    public List<String>         getLogs()           { return logs;        }
    public void                 setLogs(List<String> v) { this.logs = v;  }

    public List<OutputFileInfo> getOutputFiles()                   { return outputFiles;    }
    public void                 setOutputFiles(List<OutputFileInfo> v) { this.outputFiles = v; }

    public String  getErrorMessage()          { return errorMessage;    }
    public void    setErrorMessage(String v)  { this.errorMessage = v; }

    public LocalDateTime getCreatedAt()              { return createdAt;     }
    public void          setCreatedAt(LocalDateTime v) { this.createdAt = v; }

    public LocalDateTime getUpdatedAt()              { return updatedAt;     }
    public void          setUpdatedAt(LocalDateTime v) { this.updatedAt = v; }
}
