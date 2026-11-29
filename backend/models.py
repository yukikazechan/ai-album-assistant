from sqlalchemy import Column, Integer, String, Float, Boolean, Text, ForeignKey, JSON
from sqlalchemy.orm import relationship
from database import Base

class TaskModel(Base):
    __tablename__ = "tasks"

    id = Column(String, primary_key=True, index=True)
    status = Column(String, default="idle")
    start_time = Column(String)
    
    # Progress
    total = Column(Integer, default=0)
    processed = Column(Integer, default=0)
    successful = Column(Integer, default=0)
    failed = Column(Integer, default=0)
    percentage = Column(Float, default=0.0)
    current_batch = Column(Integer, default=0)
    total_batches = Column(Integer, default=0)
    
    error = Column(String, nullable=True)
    config = Column(JSON, nullable=True)
    
    # Results linkage
    results = relationship("ImageResultModel", back_populates="task")

class ImageResultModel(Base):
    __tablename__ = "results"

    id = Column(String, primary_key=True, index=True)
    task_id = Column(String, ForeignKey("tasks.id"))
    
    image_path = Column(String, index=True)
    thumb_url = Column(String, nullable=True)
    status = Column(String, default="completed")
    processed_at = Column(String)
    
    # Classification Data (JSON)
    category = Column(String, nullable=True)
    subcategory = Column(String, nullable=True)
    tags = Column(JSON, nullable=True) 
    description = Column(Text, nullable=True)
    confidence = Column(Float, default=0.0)
    size = Column(Integer, default=0)
    md5 = Column(String, index=True, nullable=True)
    
    task = relationship("TaskModel", back_populates="results")

class ConfigModel(Base):
    """Key-value store for application configuration"""
    __tablename__ = "config"
    
    key = Column(String, primary_key=True, index=True)
    value = Column(JSON, nullable=True)

